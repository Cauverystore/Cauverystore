package com.cauverystore.service;

import com.cauverystore.entities.AgentJob;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SupplierPhotoServiceTest {

    @Test
    void onlySupplierPhotoLinksAreFetched() {
        assertTrue(SupplierPhotoService.allowed("https://cdn.shopify.com/s/files/1/a.jpg?v=1"));
        assertTrue(SupplierPhotoService.allowed("https://deodap.in/cdn/shop/files/a.jpg"));
        assertFalse(SupplierPhotoService.allowed("http://cdn.shopify.com/a.jpg"), "plain http");
        assertFalse(SupplierPhotoService.allowed("https://evil.example/a.jpg"));
        assertFalse(SupplierPhotoService.allowed("https://cdn.shopify.com.evil.example/a.jpg"));
        assertFalse(SupplierPhotoService.allowed("https://user@cdn.shopify.com/a.jpg"));
        assertFalse(SupplierPhotoService.allowed("https://cdn.shopify.com:8443/a.jpg"));
        assertFalse(SupplierPhotoService.allowed("https://169.254.169.254/latest"));
        assertFalse(SupplierPhotoService.allowed("not a link"));
    }

    @Test
    void photosFromTheSuppliersOwnSiteAreAllowed() {
        String source = "https://retailing.factori.com/product/lunch-box";
        assertTrue(SupplierPhotoService.allowed("https://cdn.factori.com/img/a.jpg", source));
        assertTrue(SupplierPhotoService.allowed("https://retailing.factori.com/img/a.jpg", source));
        assertTrue(SupplierPhotoService.allowed("https://d111.cloudfront.net/a.jpg", source));
        assertFalse(SupplierPhotoService.allowed("https://evil.example/a.jpg", source));
        assertFalse(SupplierPhotoService.allowed("https://factori.com.evil.example/a.jpg", source));
        assertFalse(SupplierPhotoService.allowed("https://10.0.0.5/a.jpg", source));
        assertFalse(SupplierPhotoService.allowed("https://cdn.factori.com:8443/a.jpg", source));
    }

    @Test
    void readsAtMostFivePhotoLinksFromTheDraft() {
        AgentJob j = new AgentJob();
        j.setDraftJson("{\"imageUrls\":[\"https://cdn.shopify.com/1.jpg\",\"https://evil.example/x.jpg\","
                + "\"https://cdn.shopify.com/2.jpg\",\"https://cdn.shopify.com/2.jpg\",\"https://cdn.shopify.com/3.jpg\","
                + "\"https://cdn.shopify.com/4.jpg\",\"https://cdn.shopify.com/5.jpg\",\"https://cdn.shopify.com/6.jpg\"]}");
        List<String> links = SupplierPhotoService.photoLinks(j);
        assertEquals(5, links.size());
        assertFalse(links.contains("https://evil.example/x.jpg"));
        assertEquals("https://cdn.shopify.com/2.jpg", links.get(0), "the clean second photo becomes the main one");
        assertEquals("https://cdn.shopify.com/1.jpg", links.get(4), "the supplier's cover photo goes last");
    }

    @Test
    void noDraftMeansNoPhotos() {
        assertTrue(SupplierPhotoService.photoLinks(new AgentJob()).isEmpty());
        AgentJob bad = new AgentJob();
        bad.setDraftJson("not json");
        assertTrue(SupplierPhotoService.photoLinks(bad).isEmpty());
    }

    /** Run by hand with -Dlive=true: downloads one real DeoDap photo. */
    @Test
    @EnabledIfSystemProperty(named = "live", matches = "true")
    void downloadsARealSupplierPhoto() throws Exception {
        SupplierPhotoService s = new SupplierPhotoService(null, null, null);
        SupplierPhotoService.Photo p = s.download(
                "https://cdn.shopify.com/s/files/1/0782/3284/6646/files/02_egg-box.jpg?v=1759468507");
        assertEquals("image/jpeg", p.type());
        assertTrue(p.bytes().length > 10_000);
        System.out.println("LIVE: downloaded " + p.bytes().length + " bytes, " + p.type());
    }

    @Test
    void coverPhotoGoesLast() {
        assertEquals(List.of("b", "c", "a"), SupplierPhotoService.coverLast(List.of("a", "b", "c")));
        assertEquals(List.of("a"), SupplierPhotoService.coverLast(List.of("a")));
        assertEquals(List.of("b", "c", "d", "e", "a"), SupplierPhotoService.coverLast(List.of("a", "b", "c", "d", "e", "f", "g")));
    }
}
