package com.cauverystore.controller;

import com.cauverystore.entities.Conversation;
import com.cauverystore.entities.ConversationMessage;
import com.cauverystore.entities.Faq;
import com.cauverystore.entities.Role;
import com.cauverystore.entities.User;
import com.cauverystore.repository.ConversationMessageRepository;
import com.cauverystore.repository.ConversationRepository;
import com.cauverystore.repository.FaqRepository;
import com.cauverystore.repository.UserRepository;
import com.cauverystore.config.JwtUtil;
import com.cauverystore.service.EmailService;
import com.cauverystore.service.MessagingService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Runs against a local stand-in for Telegram and Meta; nothing leaves this machine. */
@SpringBootTest(properties = {"messages.autoreply.first-check-ms=3600000", "support.autoreply.first-check-ms=3600000",
        "messages.telegram.token=T0K", "messages.telegram.secret=tg-secret", "messages.meta.app-secret=meta-secret",
        "messages.meta.verify-token=verify-me", "messages.whatsapp.token=wa", "messages.whatsapp.phone-number-id=555",
        "messages.facebook.page-id=777", "messages.facebook.page-token=pt", "messages.instagram.account-id=888",
        "messages.notify-email=owner@example.com"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Tag("integration")
class MessagingIntegrationTest {

    static final List<String> SENT = new CopyOnWriteArrayList<>();
    static volatile int answer = 200;
    static final HttpServer FAKE;

    static {
        try {
            FAKE = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            FAKE.createContext("/", ex -> {
                String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                SENT.add(ex.getRequestURI().getPath() + " " + body);
                String id = UUID.randomUUID().toString();
                byte[] out = (answer == 200 ? "{\"ok\":true,\"result\":{\"message_id\":\"" + id + "\"},\"messages\":[{\"id\":\"" + id
                        + "\"}],\"message_id\":\"" + id + "\"}" : "{\"description\":\"blocked by user\"}").getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(answer, out.length);
                ex.getResponseBody().write(out);
                ex.close();
            });
            FAKE.start();
        } catch (Exception e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void fake(DynamicPropertyRegistry r) {
        String url = "http://127.0.0.1:" + FAKE.getAddress().getPort();
        r.add("messages.telegram.api", () -> url);
        r.add("messages.meta.api", () -> url);
    }

    @AfterAll
    static void stop() {
        FAKE.stop(0);
    }

    @Autowired MockMvc mvc;
    @Autowired MessagingService messaging;
    @Autowired ConversationRepository conversations;
    @Autowired ConversationMessageRepository messages;
    @Autowired FaqRepository faqs;
    @Autowired UserRepository users;
    @Autowired JwtUtil jwt;
    @MockBean EmailService email;

    @Autowired javax.sql.DataSource db;

    /** This test empties tables, so it only runs on a throwaway database. */
    @BeforeEach
    void fresh() throws Exception {
        try (var c = db.getConnection()) {
            assertTrue(c.getCatalog().toLowerCase().endsWith("test") || c.getCatalog().equalsIgnoreCase("TESTDB"), "Not a test database");
        }
        messages.deleteAll();
        conversations.deleteAll();
        faqs.deleteAll();
        SENT.clear();
        answer = 200;
        ReflectionTestUtils.setField(messaging, "live", true);
        Faq f = new Faq();
        f.setQuestion("How long does shipping take?");
        f.setAnswer("Orders usually arrive in 5 days.");
        f.setActive(true);
        faqs.save(f);
    }

    private void telegram(int id, String text) throws Exception {
        mvc.perform(post("/api/messages/telegram").header("X-Telegram-Bot-Api-Secret-Token", "tg-secret").contentType("application/json")
                .content("{\"message\":{\"message_id\":" + id + ",\"chat\":{\"id\":42,\"type\":\"private\"},\"from\":{\"first_name\":\"Asha\"},\"text\":\""
                        + text + "\"}}")).andExpect(status().isOk());
    }

    private static String sign(String body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("meta-secret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
    }

    private void meta(String body) throws Exception {
        mvc.perform(post("/api/messages/meta").header("X-Hub-Signature-256", sign(body)).contentType("application/json").content(body))
                .andExpect(status().isOk());
    }

    private static String whatsapp(String phoneId, String id, String text) {
        return "{\"object\":\"whatsapp_business_account\",\"entry\":[{\"changes\":[{\"value\":{\"metadata\":{\"phone_number_id\":\"" + phoneId
                + "\"},\"contacts\":[{\"wa_id\":\"919999900000\",\"profile\":{\"name\":\"Ravi ர\"}}],\"messages\":[{\"from\":\"919999900000\",\"id\":\""
                + id + "\",\"type\":\"text\",\"text\":{\"body\":\"" + text + "\"}}]}}]}]}";
    }

    private Conversation only() {
        List<Conversation> all = conversations.findAll();
        assertEquals(1, all.size());
        return all.get(0);
    }

    private ConversationMessage firstFromCustomer() {
        return messages.findAll().stream().filter(m -> "CUSTOMER".equals(m.getAuthor())).findFirst().orElseThrow();
    }

    @Test
    void forgedCallsAreRefusedAndSaveNothing() throws Exception {
        mvc.perform(post("/api/messages/telegram").contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/messages/telegram").header("X-Telegram-Bot-Api-Secret-Token", "x").contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized());
        String body = whatsapp("555", "a", "hi");
        mvc.perform(post("/api/messages/meta").contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/messages/meta").header("X-Hub-Signature-256", sign(body)).contentType("application/json").content(body + " "))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/messages/meta").param("hub.mode", "subscribe").param("hub.verify_token", "no").param("hub.challenge", "9"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/messages/meta").param("hub.mode", "subscribe").param("hub.verify_token", "verify-me").param("hub.challenge", "987"))
                .andExpect(status().isOk()).andExpect(content().string("987"));
        assertEquals(0, conversations.count());
    }

    @Test
    void strangersAndShoppersCannotReadTheMessages() throws Exception {
        mvc.perform(get("/api/admin/messages")).andExpect(status().is4xxClientError());
        mvc.perform(get("/api/admin/messages").with(as(Role.CUSTOMER))).andExpect(status().isForbidden());
    }

    @Test
    void aSimpleQuestionIsAnsweredOnceEvenIfDeliveredTwice() throws Exception {
        telegram(1, "How long does shipping take?");
        telegram(1, "How long does shipping take?");
        messaging.sweep();
        messaging.sweep();
        assertEquals(1, SENT.size());
        assertTrue(SENT.get(0).startsWith("/botT0K/sendMessage"));
        assertTrue(SENT.get(0).contains("Orders usually arrive in 5 days."));
        assertTrue(SENT.get(0).contains("automatic reply"));
        assertEquals("ANSWERED", firstFromCustomer().getStatus());
        assertEquals("OPEN", only().getStatus());
    }

    @Test
    void previewModeSendsNothing() throws Exception {
        ReflectionTestUtils.setField(messaging, "live", false);
        telegram(1, "How long does shipping take?");
        messaging.sweep();
        assertTrue(SENT.isEmpty());
        assertEquals("PREVIEW", firstFromCustomer().getStatus());
        assertTrue(firstFromCustomer().getSuggestion().contains("5 days"));
        assertEquals("NEEDS_PERSON", only().getStatus());
    }

    @Test
    void refundsComplaintsAndRequestsForAPersonAreNeverAnsweredAutomatically() throws Exception {
        String[] texts = {"I want a refund", "my parcel is damaged", "PERSON", "stop", "how long does shipping take? this is a scam", "what is love"};
        for (int i = 0; i < texts.length; i++) {
            messages.deleteAll();
            conversations.deleteAll();
            telegram(100 + i, texts[i]);
            messaging.sweep();
            assertTrue(SENT.isEmpty(), texts[i]);
            assertEquals("NEEDS_PERSON", firstFromCustomer().getStatus(), texts[i]);
        }
        verify(email, atLeastOnce()).sendSupportReply(eqOwner(), any(), argThat(t -> !t.contains("refund") && !t.contains("damaged")));
    }

    private static String eqOwner() {
        return org.mockito.ArgumentMatchers.eq("owner@example.com");
    }

    @Test
    void orderQuestionsNeverRevealAnOrder() throws Exception {
        telegram(1, "where is my order 12");
        messaging.sweep();
        assertEquals(1, SENT.size());
        assertTrue(SENT.get(0).contains("Please sign in"));
        assertFalse(SENT.get(0).contains("Tracking number"));
    }

    @Test
    void afterAPersonRepliesTheRulesStayQuiet() throws Exception {
        telegram(1, "I want a refund");
        messaging.sweep();
        messaging.reply(only().getId(), "We will check this for you.", "admin");
        assertEquals(1, SENT.size());
        assertEquals("DONE", firstFromCustomer().getStatus());
        telegram(2, "How long does shipping take?");
        messaging.sweep();
        assertEquals(1, SENT.size());
    }

    @Test
    void aFailedSendIsShownAndNotRetried() throws Exception {
        answer = 403;
        telegram(1, "How long does shipping take?");
        messaging.sweep();
        messaging.sweep();
        assertEquals(1, SENT.size());
        assertEquals("NEEDS_PERSON", firstFromCustomer().getStatus());
        ConversationMessage failed = messages.findFirstByChannelAndStatusOrderByIdDesc("TELEGRAM", "FAILED");
        assertTrue(failed.getReason().contains("blocked by user"));
        assertFalse(failed.getReason().contains("T0K"));
        assertThrows(IllegalStateException.class, () -> messaging.reply(only().getId(), "hi", "admin"));
    }

    @Test
    void whatsAppWorksAndOtherNumbersAreIgnored() throws Exception {
        meta(whatsapp("999", "other", "How long does shipping take?"));
        assertEquals(0, conversations.count());
        meta(whatsapp("555", "wamid.1", "How long does shipping take?"));
        messaging.sweep();
        assertEquals(1, SENT.size());
        assertTrue(SENT.get(0).startsWith("/v24.0/555/messages"));
        assertTrue(SENT.get(0).contains("\"to\":\"919999900000\""));
        assertEquals("Ravi ர", only().getCustomerName());

        ConversationMessage out = messages.findAll().stream().filter(m -> "BOT".equals(m.getAuthor())).findFirst().orElseThrow();
        meta("{\"object\":\"whatsapp_business_account\",\"entry\":[{\"changes\":[{\"value\":{\"metadata\":{\"phone_number_id\":\"555\"},\"statuses\":[{\"id\":\""
                + out.getExternalId() + "\",\"status\":\"failed\",\"errors\":[{\"title\":\"Not on WhatsApp\"}]}]}}]}]}");
        assertEquals("FAILED", messages.findById(out.getId()).orElseThrow().getStatus());
    }

    @Test
    void namesAreFilledInLaterAndStaffNamesAreKept() throws Exception {
        String noName = whatsapp("555", "n1", "hello").replace("Ravi ர", "");
        meta(noName);
        Long id = only().getId();
        assertEquals("", only().getCustomerName());
        var admin = as(Role.ADMIN);
        mvc.perform(get("/api/admin/messages/" + id).with(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.conversation.name").value("Customer 0000")).andExpect(jsonPath("$.conversation.named").value(false));
        meta(whatsapp("555", "n2", "hello again"));
        assertEquals("Ravi ர", only().getCustomerName());

        mvc.perform(put("/api/admin/messages/" + id + "/name").contentType("application/json").content("{\"name\":\"x\"}"))
                .andExpect(status().is4xxClientError());
        assertEquals("Ravi ர", only().getCustomerName());
        rename(id, admin, "  Ravi -\\n Tirupur ", 200);
        assertEquals("Ravi - Tirupur", only().getCustomerName());
        meta(whatsapp("555", "n3", "me again"));
        assertEquals("Ravi - Tirupur", only().getCustomerName());
        rename(id, admin, "x".repeat(81), 400);
        rename(id + 9999, admin, "x", 404);
        assertEquals("Ravi - Tirupur", only().getCustomerName());

        rename(id, admin, "", 200);
        meta(whatsapp("555", "n4", "once more"));
        assertEquals("Ravi ர", only().getCustomerName());
        assertEquals(4, messages.findAll().stream().filter(m -> "CUSTOMER".equals(m.getAuthor())).count());
    }

    private void rename(Long id, org.springframework.test.web.servlet.request.RequestPostProcessor admin, String name, int expected) throws Exception {
        mvc.perform(put("/api/admin/messages/" + id + "/name").with(admin).contentType("application/json")
                .content("{\"name\":\"" + name + "\"}")).andExpect(status().is(expected));
    }

    @Test
    void whatsAppRepliesStopAfterTwentyFourHours() throws Exception {
        meta(whatsapp("555", "wamid.1", "I want a refund"));
        Conversation c = only();
        c.setLastInboundAt(LocalDateTime.now().minusHours(25));
        conversations.save(c);
        assertThrows(IllegalStateException.class, () -> messaging.reply(c.getId(), "hello", "admin"));
        assertTrue(SENT.isEmpty());
    }

    @Test
    void instagramAndFacebookStaySeparateAndEchoesAreIgnored() throws Exception {
        String msg = "\"messaging\":[{\"sender\":{\"id\":\"31\"},\"message\":{\"mid\":\"%s\",\"text\":\"How long does shipping take?\"%s}}]}]}";
        meta("{\"object\":\"page\",\"entry\":[{\"id\":\"777\"," + msg.formatted("f1", ""));
        meta("{\"object\":\"instagram\",\"entry\":[{\"id\":\"888\"," + msg.formatted("i1", ""));
        meta("{\"object\":\"page\",\"entry\":[{\"id\":\"777\"," + msg.formatted("f2", ",\"is_echo\":true"));
        meta("{\"object\":\"page\",\"entry\":[{\"id\":\"1\"," + msg.formatted("f3", ""));
        assertEquals(2, conversations.count());
        assertEquals(2, messages.count());
        messaging.sweep();
        assertEquals(2, SENT.size());
        SENT.forEach(s -> assertTrue(s.startsWith("/v24.0/777/messages")));
    }

    @Test
    void photosWaitForAPerson() throws Exception {
        meta("{\"object\":\"whatsapp_business_account\",\"entry\":[{\"changes\":[{\"value\":{\"metadata\":{\"phone_number_id\":\"555\"},"
                + "\"messages\":[{\"from\":\"91\",\"id\":\"p1\",\"type\":\"image\",\"image\":{\"caption\":\"How long does shipping take?\"}}]}}]}]}");
        messaging.sweep();
        assertTrue(SENT.isEmpty());
        assertEquals("NEEDS_PERSON", only().getStatus());
    }

    @Test
    void theWebsiteChatReachesAPersonAndBack() throws Exception {
        var boss = as(Role.SUPER_ADMIN);
        String start = mvc.perform(post("/api/messages/web").contentType("application/json")
                .content("{\"text\":\"Need help\",\"clientId\":\"abcd-1234\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String token = start.replaceAll(".*\"token\":\"([^\"]+)\".*", "$1");
        Conversation c = only();
        assertFalse(c.getExternalId().contains(token), "only a fingerprint of the token is kept");
        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/api/messages/web").header("X-Chat-Token", token).contentType("application/json")
                    .content("{\"text\":\"Hello?\",\"clientId\":\"abcd-5678\"}")).andExpect(status().isOk());
        }
        assertEquals(2, messages.findByConversationIdOrderByIdDesc(c.getId(), PageRequest.of(0, 10)).size(), "a repeated send is kept once");
        messaging.sweep();

        mvc.perform(get("/api/admin/messages").with(boss).param("channel", "web")).andExpect(status().isOk())
                .andExpect(jsonPath("$.waiting").value(1)).andExpect(jsonPath("$.items[0].unread").value(2));
        mvc.perform(get("/api/admin/messages/" + c.getId()).with(boss)).andExpect(status().isOk()).andExpect(jsonPath("$.messages.length()").value(2));
        mvc.perform(post("/api/admin/messages/" + c.getId() + "/reply").with(boss).contentType("application/json").content("{\"text\":\"Happy to help\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/messages/web").header("X-Chat-Token", token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(3)).andExpect(jsonPath("$.items[2].text").value("Happy to help"))
                .andExpect(jsonPath("$.items[2].from").value("person"));
        mvc.perform(get("/api/messages/web").header("X-Chat-Token", "A".repeat(43))).andExpect(status().isNotFound());
        mvc.perform(get("/api/messages/web")).andExpect(status().isNotFound());

        mvc.perform(delete("/api/admin/messages/" + c.getId()).with(boss)).andExpect(status().isNoContent());
        assertEquals(0, messages.count());
    }

    /** A real signed-in user with a real token. */
    private org.springframework.test.web.servlet.request.RequestPostProcessor as(Role role) {
        String name = role.name().toLowerCase() + "-" + UUID.randomUUID();
        User u = new User();
        u.setUsername(name);
        u.setEmail(name + "@example.com");
        u.setFullName(name);
        u.setRole(role);
        u.setStatus("ACTIVE");
        u.setActive(true);
        u.setTokenVersion(0);
        u = users.save(u);
        String token = jwt.generateAccessToken(u.getEmail(), u.getId(), u.getUsername(), List.of(role.name()), 0);
        return r -> {
            r.addHeader("Authorization", "Bearer " + token);
            return r;
        };
    }

    @Test
    void aSignedInShoppersChatIsHiddenFromOthersAndRemovedWithTheAccount() throws Exception {
        String token = messaging.startWeb(null, "guest", "abcd-1234");
        Conversation c = only();
        c.setUserId(5L);
        conversations.save(c);
        assertNull(messaging.webMessages(token, null));
        assertNull(messaging.webMessages(token, 6L));
        assertFalse(messaging.sendWeb(token, 6L, "x", "abcd-9999"));
        assertEquals(1, messaging.webMessages(token, 5L).size());
        messaging.deleteForUser(5L);
        assertEquals(0, conversations.count());
        assertEquals(0, messages.count());
    }

    @Test
    void theChannelListShowsNoKeysAndTelegramCanBeConnected() throws Exception {
        var boss = as(Role.SUPER_ADMIN);
        String s = mvc.perform(get("/api/admin/messages/channels").with(boss)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertFalse(s.contains("T0K") || s.contains("tg-secret") || s.contains("meta-secret"));
        mvc.perform(post("/api/admin/messages/telegram/connect").with(boss)).andExpect(status().isOk());
        assertTrue(SENT.get(0).startsWith("/botT0K/setWebhook"));
        assertTrue(SENT.get(0).contains("/api/messages/telegram"));
    }
}
