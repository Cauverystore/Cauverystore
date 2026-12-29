package com.cauverystore.service;

import com.cauverystore.config.CacheConfig;
import com.cauverystore.entities.*;
import com.cauverystore.repository.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The cached product lists outlive the request that loaded them, so they must be complete when they
 * are stored. Otherwise the next request gets a broken answer, and the page says there are no
 * products. Mocked repositories cannot show this: only real entities load their lists on first use.
 */
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ImportAutoConfiguration(JacksonAutoConfiguration.class)
@Import({CacheConfig.class, ProductService.class})
// A test transaction would keep a session open and hide the fault this is here to catch.
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ProductListCacheDatabaseTest {

    private static final long SELLER = 876543L;

    @Autowired ProductService service;
    @Autowired TestEntityManager db;
    @Autowired PlatformTransactionManager tx;
    /** The same one the website answers with. */
    @Autowired ObjectMapper json;

    @MockBean AuthorizationService authorization;
    @MockBean HsnClassificationService hsn;
    @MockBean ListingEligibilityService eligibility;
    @MockBean ImagePipelineClient imagePipeline;
    @MockBean ProductComplianceService compliance;
    @MockBean ProductComplianceWorkflowService workflow;

    private Long productId;

    @BeforeEach
    void aProductWithEverythingThePageShows() {
        service.evictProductCache();
        productId = new TransactionTemplate(tx).execute(s -> {
            User shopper = new User();
            shopper.setUsername("cache-shopper");
            shopper.setEmail("cache-shopper@example.com");
            shopper.setPassword("x");
            shopper.setRole(Role.CUSTOMER);
            db.persist(shopper);
            Category fashion = new Category();
            fashion.setName("Cache fashion");
            db.persist(fashion);

            Product p = new Product();
            p.setName("Cache T-shirt");
            p.setPrice(450.0);
            p.setStock(4);
            p.setActive(true);
            p.setApprovalStatus("approved");
            p.setSellerId(SELLER);
            p.setCategory(fashion);
            p.setBadges(new java.util.ArrayList<>(List.of("New Arrival")));
            db.persist(p);

            ProductImage image = new ProductImage();
            image.setUrl("/uploads/a.webp");
            image.setProduct(p);
            db.persist(image);
            ProductVariant size = new ProductVariant();
            size.setVariantType("Size");
            size.setVariantValue("XL");
            size.setProduct(p);
            db.persist(size);
            ProductReview review = new ProductReview();
            review.setComment("Good");
            review.setRating(5);
            review.setProduct(p);
            review.setUser(shopper);
            db.persist(review);
            ProductQuestion question = new ProductQuestion();
            question.setQuestion("Is it cotton?");
            question.setProduct(p);
            question.setUser(shopper);
            db.persist(question);
            ProductAnswer answer = new ProductAnswer();
            answer.setAnswer("Yes");
            answer.setQuestion(question);
            answer.setUser(shopper);
            db.persist(answer);
            return p.getId();
        });
    }

    @AfterEach
    void clean() {
        service.evictProductCache();
        new TransactionTemplate(tx).executeWithoutResult(s -> {
            var em = db.getEntityManager();
            for (String part : List.of("ProductAnswer", "ProductQuestion", "ProductReview", "ProductVariant", "ProductImage")) {
                em.createQuery("delete from " + part).executeUpdate();
            }
            em.remove(em.find(Product.class, productId));
            em.flush();
            em.createQuery("delete from User u where u.username = 'cache-shopper'").executeUpdate();
            em.createQuery("delete from Category c where c.name = 'Cache fashion'").executeUpdate();
        });
    }

    /** What a later page receives from the cached copy, after the request that made it has ended. */
    private void sendsCompletely(List<Product> list) throws Exception {
        JsonNode p = null;
        for (JsonNode n : json.readTree(json.writeValueAsString(list))) {
            if (n.path("id").asLong() == productId) p = n;
        }
        assertNotNull(p, "the product is missing from the list");
        assertEquals("Cache fashion", p.path("category").path("name").asText());
        assertEquals("New Arrival", p.path("badges").path(0).asText());
        assertEquals(1, p.path("images").size());
        assertEquals("XL", p.path("variants").path(0).path("variantValue").asText());
        assertEquals("Good", p.path("reviews").path(0).path("comment").asText());
        JsonNode answer = p.path("questions").path(0).path("answers").path(0);
        assertEquals("Yes", answer.path("answer").asText());
        assertFalse(p.toString().contains("cache-shopper@example.com"), "a shopper's email must not be public");
    }

    @Test
    void shoppersListIsCompleteWhoeverLoadedItFirst() throws Exception {
        service.getActiveProducts();
        sendsCompletely(service.getActiveProducts());
    }

    @Test
    void adminListIsComplete() throws Exception {
        service.getAllProducts(null);
        sendsCompletely(service.getAllProducts(null));
    }

    @Test
    void adminPagedListAndExportIsComplete() throws Exception {
        service.getAllProducts();
        sendsCompletely(service.getAllProducts());
    }

    @Test
    void sellersListIsComplete() throws Exception {
        service.getAllProducts(SELLER);
        sendsCompletely(service.getAllProducts(SELLER));
    }
}
