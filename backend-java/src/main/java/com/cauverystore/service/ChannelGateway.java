package com.cauverystore.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * Talks to the official Telegram, WhatsApp, Instagram and Facebook services. A channel whose keys
 * are not set is simply off: nothing is accepted from it or sent to it.
 */
@Service
public class ChannelGateway {
    public static final String TELEGRAM = "TELEGRAM";
    public static final String WHATSAPP = "WHATSAPP";
    public static final String INSTAGRAM = "INSTAGRAM";
    public static final String FACEBOOK = "FACEBOOK";
    public static final String WEB = "WEB";
    public static final List<String> CHANNELS = List.of(WEB, TELEGRAM, WHATSAPP, INSTAGRAM, FACEBOOK);

    /** A send that failed, with a message safe to show (never contains a key). */
    public static class SendException extends Exception {
        public SendException(String message) {
            super(message);
        }
    }

    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    @Value("${messages.telegram.api:https://api.telegram.org}") String telegramApi;
    @Value("${messages.telegram.token:}") String telegramToken;
    @Value("${messages.telegram.secret:}") String telegramSecret;
    @Value("${messages.meta.api:https://graph.facebook.com}") String metaApi;
    @Value("${messages.meta.version:v24.0}") String metaVersion;
    @Value("${messages.meta.app-secret:}") String metaAppSecret;
    @Value("${messages.meta.verify-token:}") String metaVerifyToken;
    @Value("${messages.whatsapp.token:}") String whatsappToken;
    @Value("${messages.whatsapp.phone-number-id:}") String whatsappPhoneId;
    @Value("${messages.whatsapp.followup-template:}") String followUpTemplate;
    @Value("${messages.whatsapp.followup-language:en}") String followUpLanguage;
    @Value("${messages.facebook.page-id:}") String pageId;
    @Value("${messages.facebook.page-token:}") String pageToken;
    @Value("${messages.instagram.account-id:}") String instagramId;
    @Value("${messages.public-url:https://cauvery-store-backend-production.up.railway.app}") String publicUrl;

    public ChannelGateway(ObjectMapper json) {
        this.json = json;
    }

    public boolean isConfigured(String channel) {
        return switch (channel) {
            case WEB -> true;
            case TELEGRAM -> set(telegramToken) && set(telegramSecret);
            case WHATSAPP -> metaReady() && set(whatsappToken) && set(whatsappPhoneId);
            case FACEBOOK -> metaReady() && set(pageId) && set(pageToken);
            case INSTAGRAM -> metaReady() && set(pageId) && set(pageToken) && set(instagramId);
            default -> false;
        };
    }

    public boolean metaReady() {
        return set(metaAppSecret) && set(metaVerifyToken);
    }

    /** Meta only allows ordinary replies within 24 hours of the customer's last message. */
    public static boolean hasReplyWindow(String channel) {
        return WHATSAPP.equals(channel) || INSTAGRAM.equals(channel) || FACEBOOK.equals(channel);
    }

    public static boolean fits(String channel, String text) {
        if (INSTAGRAM.equals(channel)) return text.getBytes(StandardCharsets.UTF_8).length <= 1000;
        return text.length() <= (FACEBOOK.equals(channel) ? 2000 : 4000);
    }

    public boolean telegramSecretValid(String given) {
        return set(telegramSecret) && same(telegramSecret, given);
    }

    public boolean metaVerifyTokenValid(String given) {
        return set(metaVerifyToken) && same(metaVerifyToken, given);
    }

    /** X-Hub-Signature-256 is "sha256=" + HMAC-SHA256 of the exact bytes received. */
    public boolean metaSignatureValid(String header, byte[] body) {
        if (!set(metaAppSecret) || header == null || body == null || !header.startsWith("sha256=")) return false;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(metaAppSecret.trim().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return same(HexFormat.of().formatHex(mac.doFinal(body)), header.substring(7).trim());
        } catch (Exception e) {
            return false;
        }
    }

    public boolean isOurWhatsApp(String phoneNumberId) {
        return isConfigured(WHATSAPP) && whatsappPhoneId.trim().equals(phoneNumberId);
    }

    public boolean isOurPage(String channel, String id) {
        return isConfigured(channel) && (INSTAGRAM.equals(channel) ? instagramId : pageId).trim().equals(id);
    }

    /** Sends one text and returns the channel's id for it. */
    public String send(String channel, String to, String text) throws SendException {
        if (!isConfigured(channel)) throw new SendException("This channel is not set up yet.");
        switch (channel) {
            case TELEGRAM: {
                JsonNode r = post(telegramApi + "/bot" + telegramToken.trim() + "/sendMessage", null,
                        Map.of("chat_id", to, "text", text), "Telegram");
                String id = r.path("result").path("message_id").asText("");
                return id.isBlank() ? null : to + ":" + id;
            }
            case WHATSAPP: {
                Map<String, Object> body = whatsAppTo(to);
                body.put("type", "text");
                body.put("text", Map.of("preview_url", false, "body", text));
                JsonNode r = post(graph(whatsappPhoneId), whatsappToken, body, "WhatsApp");
                return blankToNull(r.path("messages").path(0).path("id").asText(""));
            }
            case FACEBOOK:
            case INSTAGRAM: {
                JsonNode r = post(graph(pageId), pageToken, Map.of("recipient", Map.of("id", to),
                        "messaging_type", "RESPONSE", "message", Map.of("text", text)),
                        INSTAGRAM.equals(channel) ? "Instagram" : "Facebook");
                return blankToNull(r.path("message_id").asText(""));
            }
            default:
                return null; // WEB: the visitor's page collects it.
        }
    }

    /** A phone number goes in "to"; a customer who hides their number is reached by their user id in "recipient". */
    static Map<String, Object> whatsAppTo(String to) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("messaging_product", "whatsapp");
        m.put("recipient_type", "individual");
        m.put(isPhone(to) ? "to" : "recipient", to);
        return m;
    }

    public static boolean isPhone(String id) {
        return id != null && id.matches("[0-9]{6,20}");
    }

    /** A file fetched from WhatsApp. */
    public record Download(byte[] bytes, String mimeType) {}

    static final long MAX_MEDIA_BYTES = 30L * 1024 * 1024;

    /**
     * Fetches a customer's photo or file from WhatsApp: first its short-lived address, then the file itself.
     * WhatsApp keeps files for a limited time (about 30 days), so old ones may be gone.
     */
    public Download whatsAppMedia(String mediaId) throws SendException {
        if (!isConfigured(WHATSAPP)) throw new SendException("WhatsApp is not set up yet.");
        if (mediaId == null || !mediaId.matches("[0-9]{1,40}")) throw new SendException("This attachment can't be found.");
        String gone = "WhatsApp no longer has this file. It keeps files for about 30 days. Please ask the customer to send it again.";
        try {
            HttpRequest info = HttpRequest.newBuilder(URI.create(metaApi + "/" + metaVersion.trim() + "/" + mediaId
                            + "?phone_number_id=" + whatsappPhoneId.trim()))
                    .timeout(Duration.ofSeconds(20)).header("Authorization", "Bearer " + whatsappToken.trim()).GET().build();
            HttpResponse<String> r = http.send(info, HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() / 100 != 2) throw new SendException(gone);
            JsonNode n = json.readTree(r.body());
            String url = n.path("url").asText("");
            if (n.path("file_size").asLong(0) > MAX_MEDIA_BYTES) throw new SendException("This file is too large to show here.");
            URI where = URI.create(url);
            // Only fetch from Meta's own servers, never somewhere a reply could point us.
            if (!"https".equals(where.getScheme()) || where.getHost() == null || !metaHost(where.getHost())) throw new SendException(gone);
            HttpRequest file = HttpRequest.newBuilder(where).timeout(Duration.ofSeconds(60))
                    .header("Authorization", "Bearer " + whatsappToken.trim()).GET().build();
            HttpResponse<byte[]> f = http.send(file, HttpResponse.BodyHandlers.ofByteArray());
            if (f.statusCode() / 100 != 2 || f.body().length == 0) throw new SendException(gone);
            if (f.body().length > MAX_MEDIA_BYTES) throw new SendException("This file is too large to show here.");
            String mime = n.path("mime_type").asText(f.headers().firstValue("Content-Type").orElse(""));
            return new Download(f.body(), mime);
        } catch (SendException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SendException("Fetching the file was interrupted. Please try again.");
        } catch (Exception e) {
            // Never repeat the exception text: it can contain the file's private address.
            throw new SendException("WhatsApp could not be reached. Please try again in a minute.");
        }
    }

    boolean metaHost(String host) {
        String h = host.toLowerCase(java.util.Locale.ROOT);
        return h.equals("lookaside.fbsbx.com") || h.endsWith(".fbsbx.com") || h.endsWith(".whatsapp.net")
                || h.endsWith(".facebook.com") || h.endsWith(".fbcdn.net") || hostOf(metaApi).equals(h);
    }

    private static String hostOf(String url) {
        try {
            String h = URI.create(url).getHost();
            return h == null ? "" : h.toLowerCase(java.util.Locale.ROOT);
        } catch (Exception e) {
            return "";
        }
    }

    /** Whether a follow-up template is set, so chats past the 24-hour window can be reopened. */
    public boolean followUpReady() {
        return isConfigured(WHATSAPP) && set(followUpTemplate);
    }

    /** Sends the approved follow-up template (no customer data in it) and returns WhatsApp's id for it. */
    public String sendWhatsAppFollowUp(String to) throws SendException {
        if (!followUpReady()) throw new SendException("The WhatsApp follow-up message is not set up yet.");
        String lang = set(followUpLanguage) ? followUpLanguage.trim() : "en";
        Map<String, Object> body = whatsAppTo(to);
        body.put("type", "template");
        body.put("template", Map.of("name", followUpTemplate.trim(), "language", Map.of("code", lang)));
        JsonNode r = post(graph(whatsappPhoneId), whatsappToken, body, "WhatsApp");
        return blankToNull(r.path("messages").path(0).path("id").asText(""));
    }

    /** Tells Telegram where to deliver messages. Safe to press more than once. */
    public String connectTelegram() throws SendException {
        if (!isConfigured(TELEGRAM)) throw new SendException("Set the Telegram keys in Railway first.");
        String url = publicUrl.trim().replaceAll("/+$", "") + "/api/messages/telegram";
        post(telegramApi + "/bot" + telegramToken.trim() + "/setWebhook", null,
                Map.of("url", url, "secret_token", telegramSecret.trim(), "allowed_updates", List.of("message")), "Telegram");
        return url;
    }

    private String graph(String id) {
        return metaApi + "/" + metaVersion.trim() + "/" + id.trim() + "/messages";
    }

    private JsonNode post(String url, String bearer, Object body, String name) throws SendException {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
            if (bearer != null) b.header("Authorization", "Bearer " + bearer.trim());
            HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
            JsonNode n;
            try {
                n = json.readTree(r.body());
            } catch (Exception e) {
                n = json.createObjectNode();
            }
            if (r.statusCode() / 100 == 2) return n;
            String why = n.path("description").asText(n.path("error").path("message").asText(""));
            throw new SendException(name + " refused it (" + r.statusCode() + ")"
                    + (why.isBlank() ? "." : ": " + (why.length() > 150 ? why.substring(0, 150) : why)));
        } catch (SendException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SendException(name + " sending was interrupted. The message may or may not have arrived.");
        } catch (Exception e) {
            // Never repeat the exception text: it can contain the URL, and Telegram's URL contains the key.
            throw new SendException(name + " could not be reached. The message may or may not have arrived.");
        }
    }

    private static boolean same(String a, String b) {
        return b != null && MessageDigest.isEqual(a.trim().getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private static boolean set(String s) {
        return s != null && !s.isBlank();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
