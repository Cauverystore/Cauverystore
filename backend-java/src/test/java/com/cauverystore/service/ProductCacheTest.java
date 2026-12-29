package com.cauverystore.service;

import com.cauverystore.config.CacheConfig;
import com.cauverystore.entities.Discount;
import com.cauverystore.entities.Product;
import com.cauverystore.entities.ProductVariant;
import com.cauverystore.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * The product lists are cached, so every change to a product has to clear them. Uses the real
 * cache with a stand-in database, so it runs with the ordinary tests.
 */
@SpringJUnitConfig({CacheConfig.class, ProductService.class})
@ActiveProfiles("test")
class ProductCacheTest {

    @Autowired ProductService service;
    @Autowired CacheManager caches;

    @MockBean ProductRepository products;
    @MockBean ProductVariantRepository variants;
    @MockBean DiscountRepository discounts;
    @MockBean CategoryRepository categories;
    @MockBean ProductImageRepository images;
    @MockBean CartItemRepository cartItems;
    @MockBean WishlistRepository wishlist;
    @MockBean InventoryRepository inventory;
    @MockBean ProductDiscountRepository productDiscounts;
    @MockBean OrderItemRepository orderItems;
    @MockBean AuthorizationService authorization;
    @MockBean HsnClassificationService hsn;
    @MockBean ListingEligibilityService eligibility;
    @MockBean ImagePipelineClient imagePipeline;
    @MockBean ProductComplianceService compliance;
    @MockBean ProductComplianceWorkflowService workflow;

    @BeforeEach
    void aProductWithOneSize() {
        // A fresh object on every read, as a database gives, so an edit cannot reach the cached copy.
        when(products.findById(1L)).thenAnswer(i -> Optional.of(product(10)));
        when(products.findAll()).thenAnswer(i -> List.of(product(10)));
        when(products.save(any())).thenAnswer(i -> {
            int stock = i.<Product>getArgument(0).getStock();
            when(products.findAll()).thenAnswer(j -> List.of(product(stock)));
            return i.getArgument(0);
        });
        when(variants.findById(5L)).thenReturn(Optional.of(new ProductVariant()));
        when(variants.save(any())).thenAnswer(i -> i.getArgument(0));
        when(discounts.findById(9L)).thenReturn(Optional.of(new Discount()));
        when(discounts.save(any())).thenAnswer(i -> i.getArgument(0));
        service.evictProductCache();
    }

    private Product product(int stock) {
        Product p = new Product();
        p.setId(1L);
        p.setName("T-shirt");
        p.setPrice(450.0);
        p.setStock(stock);
        return p;
    }

    private void clearsTheCache(String what, Runnable change) {
        Cache cache = caches.getCache("products");
        assertNotNull(cache);
        service.getAllProducts(null);
        assertNotNull(cache.get("all"), "the list must be cached for this test to mean anything");
        change.run();
        assertNull(cache.get("all"), what + " left the old product list in the cache");
    }

    @Test
    void anEditedStockShowsInTheProductListStraightAway() {
        assertEquals(10, service.getAllProducts(null).get(0).getStock());
        Product edit = new Product();
        edit.setStock(30);
        service.updateProduct(1L, edit);
        assertEquals(30, service.getAllProducts(null).get(0).getStock());
    }

    @Test
    void everyChangeToASizeClearsTheCache() {
        clearsTheCache("addVariant", () -> service.addVariant(1L, new ProductVariant()));
        clearsTheCache("updateVariant", () -> service.updateVariant(1L, 5L, new ProductVariant()));
        clearsTheCache("deleteVariant", () -> service.deleteVariant(1L, 5L));
    }

    @Test
    void assigningAnHsnCodeStillClearsTheCache() {
        clearsTheCache("assignHsnCode", () -> service.assignHsnCode(1L, "6109", true, null));
    }

    @Test
    void photoOrderAndDiscountChangesClearTheCache() {
        clearsTheCache("addImage", () -> service.addImage(1L, "/uploads/a.webp"));
        clearsTheCache("reorderImages", () -> service.reorderImages(1L, List.of()));
        clearsTheCache("addDiscount", () -> service.addDiscount(1L, Map.of("value", 10)));
        clearsTheCache("addDiscount", () -> service.addDiscount(1L, new Discount()));
        clearsTheCache("updateDiscount", () -> service.updateDiscount(1L, 9L, new Discount()));
        clearsTheCache("deleteDiscount", () -> service.deleteDiscount(1L, 9L));
    }
}
