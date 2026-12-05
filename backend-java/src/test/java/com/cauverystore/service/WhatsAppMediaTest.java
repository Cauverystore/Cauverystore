package com.cauverystore.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;

/** Photos and files sent on WhatsApp keep their id so the desk can open them. */
class WhatsAppMediaTest {
    private final ObjectMapper json = new ObjectMapper();

    private JsonNode msg(String raw) throws Exception {
        return json.readTree(raw);
    }

    @Test
    void photoKeepsItsId() throws Exception {
        MessagingService.Media m = MessagingService.whatsAppMedia(
                msg("{\"type\":\"image\",\"image\":{\"id\":\"1234567890\",\"mime_type\":\"image/jpeg\",\"caption\":\"this one\"}}"), "image");
        assertEquals(new MessagingService.Media("1234567890", "image", null), m);
        assertEquals("[Photo - see below]", MessagingService.mediaLabel(ChannelGateway.WHATSAPP, m));
    }

    @Test
    void documentKeepsItsName() throws Exception {
        MessagingService.Media m = MessagingService.whatsAppMedia(
                msg("{\"type\":\"document\",\"document\":{\"id\":\"42\",\"filename\":\"bill.pdf\"}}"), "document");
        assertEquals("bill.pdf", m.name());
        assertEquals("[File: bill.pdf - see below]", MessagingService.mediaLabel(ChannelGateway.WHATSAPP, m));
    }

    @Test
    void oddIdsAndOtherTypesAreNotKept() throws Exception {
        assertNull(MessagingService.whatsAppMedia(msg("{\"image\":{\"id\":\"../../me\"}}"), "image"));
        assertNull(MessagingService.whatsAppMedia(msg("{\"location\":{\"latitude\":1}}"), "location"));
        assertTrue(MessagingService.mediaLabel(ChannelGateway.WHATSAPP, null).contains("ask the customer to type it"));
        assertTrue(MessagingService.mediaLabel(ChannelGateway.INSTAGRAM, null).contains("open it in Instagram"));
    }

    @Test
    void onlyFetchesFromMetaServers() {
        ChannelGateway g = new ChannelGateway(json);
        ReflectionTestUtils.setField(g, "metaApi", "https://graph.facebook.com");
        assertTrue(g.metaHost("lookaside.fbsbx.com"));
        assertTrue(g.metaHost("graph.facebook.com"));
        assertFalse(g.metaHost("evil.example.com"));
        assertFalse(g.metaHost("fbsbx.com.evil.example"));
    }

    @Test
    void refusesWhenWhatsAppIsOff() {
        ChannelGateway g = new ChannelGateway(json);
        assertThrows(ChannelGateway.SendException.class, () -> g.whatsAppMedia("123"));
    }
}
