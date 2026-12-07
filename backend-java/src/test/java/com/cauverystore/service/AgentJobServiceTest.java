package com.cauverystore.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AgentJobServiceTest {

    @Test
    void priceIsCostTimesTwoRoundedUpToEndInNine() {
        assertEquals(309, AgentJobService.priceRule(151.4));   // 302.8 -> 303 -> 309
        assertEquals(199, AgentJobService.priceRule(99.5));    // 199 already ends in 9
        assertEquals(209, AgentJobService.priceRule(100));     // 200 -> 209
        assertEquals(59, AgentJobService.priceRule(25.25));    // 50.5 -> 51 -> 59
    }

    @Test
    void onlySupplierProductLinksAreAccepted() {
        assertEquals("https://deodap.in/products/steel-bottle",
                AgentJobService.normaliseLink("https://www.deodap.in/products/steel-bottle?variant=1"));
        assertEquals("https://baapstore.com/products/silk-saree",
                AgentJobService.normaliseLink("https://baapstore.com/collections/sarees/products/silk-saree"));
        assertEquals("https://deodap.in/products/x", AgentJobService.normaliseLink("http://deodap.in/products/x")); // http upgraded
        assertNull(AgentJobService.normaliseLink("https://deodap.in/collections/kitchen")); // not a product
        assertNull(AgentJobService.normaliseLink("not a link"));
    }

    @Test
    void anySuppliersProductPageIsAccepted() {
        assertEquals("https://retailing.factori.com/product/steel-lunch-box?id=77",
                AgentJobService.normaliseLink("https://retailing.factori.com/product/steel-lunch-box?id=77&gclid=Cj0K&utm_source=google#reviews"));
        assertEquals("https://shop.example.com/products/jute-bag",
                AgentJobService.normaliseLink("http://shop.example.com/products/jute-bag?fbclid=x"));   // http becomes https
    }

    @Test
    void homePagesAndPrivateAddressesAreRefused() {
        // The owner's example: a home page with Google Ads tags is not a product.
        assertNull(AgentJobService.normaliseLink("https://retailing.factori.com/?gad_source=1&gad_campaignid=24015941695"
                + "&gclid=Cj0KCQiAz9nYBhDbARIsAHKZyovweO-Y374cjxb-Yc3DthRuUKpv1zaUIOhwL8w3oyCSN5ah4yIWRmsaAkKKEALw_wcB"));
        assertNull(AgentJobService.normaliseLink("https://retailing.factori.com"));
        assertNull(AgentJobService.normaliseLink("https://169.254.169.254/latest/meta-data"));
        assertNull(AgentJobService.normaliseLink("https://localhost/item"));
        assertNull(AgentJobService.normaliseLink("https://postgres.railway.internal/x"));
        assertNull(AgentJobService.normaliseLink("https://example.com:8080/item"));
        assertNull(AgentJobService.normaliseLink("https://user@example.com/item"));
        assertNull(AgentJobService.normaliseLink("ftp://example.com/item"));
    }

    @Test
    void supplierNameInTheProductNameIsCaught() {
        assertTrue(AgentAutoPublishService.namesSupplier("Factori Steel Lunch Box", "Factori", "https://retailing.factori.com/p/1"));
        assertTrue(AgentAutoPublishService.namesSupplier("DeoDap Egg Box", "", "https://deodap.in/products/egg"));
        assertFalse(AgentAutoPublishService.namesSupplier("Steel Lunch Box, 3 Tier", "Factori", "https://retailing.factori.com/p/1"));
    }
}
