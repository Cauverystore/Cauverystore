package com.cauverystore.controller;

import com.cauverystore.entities.Category;
import com.cauverystore.entities.Product;
import com.cauverystore.repository.CategoryRepository;
import com.cauverystore.repository.ProductRepository;
import com.cauverystore.service.SitemapService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Tag("integration")
class SitemapIntegrationTest {

    @Autowired SitemapService sitemap;
    @Autowired CategoryRepository categories;
    @Autowired ProductRepository products;

    private void tenProducts(String categoryName, String approvalStatus) {
        Category c = new Category();
        c.setName(categoryName);
        c = categories.save(c);
        for (int i = 0; i < 10; i++) {
            Product p = new Product();
            p.setName(categoryName + " item " + i);
            p.setSku(categoryName + "-" + i);
            p.setPrice(100.0);
            p.setCategory(c);
            p.setActive(true);
            p.setApprovalStatus(approvalStatus);
            products.save(p);
        }
    }

    /** A category full of products still waiting for approval is an empty, noindex page to a shopper. */
    @Test
    void listsOnlyCategoriesShoppersCanSeeProductsIn() {
        tenProducts("SitemapPending", "pending");
        tenProducts("SitemapApproved", "approved");

        String xml = sitemap.buildSitemapXml();

        assertFalse(xml.contains("/category/SitemapPending"), "pending products must not list their category");
        assertTrue(xml.contains("/category/SitemapApproved"));
        assertTrue(xml.contains("/delete-account"));
    }
}
