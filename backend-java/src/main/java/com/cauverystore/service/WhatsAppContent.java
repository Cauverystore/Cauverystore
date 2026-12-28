package com.cauverystore.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Turns every WhatsApp message type that is not plain text or a fetched file into words the desk can show:
 * locations, contacts, button taps, list choices, forms, products, orders, reactions, edits and deletions.
 * Some types never reach a business number (polls, view-once photos and so on); those say so plainly.
 */
final class WhatsAppContent {
    /** status: NEW may get an automatic reply, NEEDS_PERSON waits for you, DONE is only for information. */
    record Read(String body, String status, String reason, String draft) {}

    static final String ASK_AGAIN = "Hello! Thank you for contacting Cauvery Store. We could not open your last message. "
            + "Please send it again as text or a photo.";
    private static final int MAX_ITEMS = 20;
    private static final ObjectMapper JSON = new ObjectMapper();
    /** What WhatsApp calls the messages it will not pass on. */
    private static final Map<String, String> UNSUPPORTED = Map.ofEntries(
            Map.entry("poll_creation", "a poll"), Map.entry("poll_update", "a poll vote"),
            Map.entry("group_invite", "a group invitation"), Map.entry("gif", "a GIF"),
            Map.entry("edit", "an edited message"), Map.entry("pin", "a pinned message"),
            Map.entry("keep_in_chat", "a kept message"), Map.entry("link_preview", "a link preview"),
            Map.entry("media_placeholder", "a photo or video that is not available"),
            Map.entry("image", "a photo"), Map.entry("location", "a location"),
            Map.entry("order", "an order"), Map.entry("product", "a product"), Map.entry("reaction", "a reaction"),
            Map.entry("button", "a button message"), Map.entry("list", "a list message"),
            Map.entry("interactive", "a button or list message"), Map.entry("hsm", "a business template message"));
    private static final Map<String, String> FILES = Map.of(
            "image", "Photo", "document", "File", "audio", "Voice note or audio", "video", "Video", "sticker", "Sticker");

    private WhatsAppContent() {}

    static Read read(JsonNode m) {
        String type = m.path("type").asText("");
        JsonNode v = m.path(type);
        if (FILES.containsKey(type)) {
            return unreadable("[" + FILES.get(type) + " - WhatsApp did not pass the file on]" + line(v, "caption"));
        }
        return switch (type) {
            case "location" -> location(v);
            case "contacts" -> contacts(v);
            case "button" -> choice(first(v, "text", "payload"));
            case "interactive" -> interactive(v);
            case "order" -> order(v);
            case "reaction" -> v.path("emoji").asText("").isBlank()
                    ? info("[Removed their reaction]") : info("[Reacted " + v.path("emoji").asText() + " to a message]");
            case "revoke" -> info("[The customer deleted a message]");
            case "edit" -> edit(v.path("message"));
            case "unsupported" -> unsupported(m);
            default -> unreadable("[A WhatsApp message this desk does not know"
                    + (type.isBlank() ? "" : ": " + type) + "]");
        };
    }

    /** Where a text came from, when it was sent from an ad or a product. Empty for an ordinary message. */
    static String origin(JsonNode m) {
        String out = "";
        JsonNode ad = m.path("referral");
        if (ad.isObject()) out += "\n[Came from your ad" + after(": ", first(ad, "headline", "body")) + "]";
        String product = m.path("context").path("referred_product").path("product_retailer_id").asText("");
        if (!product.isBlank()) out += "\n[About product: " + product + "]";
        return out;
    }

    private static Read location(JsonNode v) {
        // Two numbers only: the customer's own link is never shown, so it cannot lead anywhere else.
        if (!v.path("latitude").isNumber() || !v.path("longitude").isNumber()) return unreadable("[Location - WhatsApp did not pass it on]");
        double lat = v.path("latitude").asDouble(), lon = v.path("longitude").asDouble();
        return person("[Location]" + line(v, "name") + line(v, "address")
                + "\nhttps://www.google.com/maps?q=" + BigDecimal.valueOf(lat).toPlainString() + "," + BigDecimal.valueOf(lon).toPlainString(),
                "The customer shared a location.");
    }

    private static Read contacts(JsonNode list) {
        List<String> out = new ArrayList<>();
        for (JsonNode c : list) {
            if (out.size() == MAX_ITEMS) break;
            StringBuilder b = new StringBuilder("[Contact] ").append(first(c.path("name"), "formatted_name", "first_name"));
            for (JsonNode p : c.path("phones")) b.append(after("\nPhone: ", first(p, "phone", "wa_id")));
            for (JsonNode e : c.path("emails")) b.append(after("\nEmail: ", e.path("email").asText("")));
            b.append(after("\nCompany: ", c.path("org").path("company").asText("")));
            for (JsonNode a : c.path("addresses")) {
                List<String> parts = new ArrayList<>();
                for (String k : List.of("street", "city", "state", "zip", "country")) {
                    if (!a.path(k).asText("").isBlank()) parts.add(a.path(k).asText());
                }
                b.append(after("\nAddress: ", String.join(", ", parts)));
            }
            out.add(b.toString().trim());
        }
        if (out.isEmpty()) return unreadable("[Contact - WhatsApp did not pass it on]");
        return person(String.join("\n\n", out), "The customer shared a contact.");
    }

    private static Read interactive(JsonNode v) {
        String kind = v.path("type").asText("");
        JsonNode d = v.path(kind);
        return switch (kind) {
            case "button_reply", "list_reply" -> choice(first(d, "title", "id"));
            case "product" -> {
                String price = d.path("price_amount").isNumber()
                        ? after("\nPrice: ", (d.path("currency_code").asText("") + " "
                            + BigDecimal.valueOf(d.path("price_amount").asLong(), 3).stripTrailingZeros().toPlainString()).trim()) : "";
                yield person("[Product] " + first(d, "title", "retailer_id") + line(d, "description") + price, "The customer sent a product.");
            }
            case "nfm_reply" -> form(d);
            default -> unreadable("[A WhatsApp reply this desk does not know" + after(": ", kind) + "]");
        };
    }

    private static Read form(JsonNode d) {
        StringBuilder b = new StringBuilder("[Form filled in]");
        try {
            JSON.readTree(d.path("response_json").asText("{}")).fields().forEachRemaining(f -> {
                if ("flow_token".equals(f.getKey())) return;
                b.append("\n").append(f.getKey().replace('_', ' ')).append(": ")
                        .append(f.getValue().isValueNode() ? f.getValue().asText() : f.getValue().toString());
            });
        } catch (Exception e) {
            b.append(line(d, "body"));
        }
        return person(b.toString(), "The customer filled in a form.");
    }

    private static Read order(JsonNode v) {
        StringBuilder b = new StringBuilder("[Order request - not paid]");
        int n = 0;
        for (JsonNode i : v.path("product_items")) {
            if (n++ == MAX_ITEMS) {
                b.append("\n...and more items");
                break;
            }
            b.append("\n").append(i.path("quantity").asText("1")).append(" x ").append(i.path("product_retailer_id").asText("unknown product"));
            b.append(after(" at ", (i.path("currency").asText("") + " " + i.path("item_price").asText("")).trim()));
        }
        return person(b + line(v, "text"), "The customer sent a product order on WhatsApp.");
    }

    private static Read edit(JsonNode m) {
        String type = m.path("type").asText("");
        String text = "text".equals(type) ? m.path("text").path("body").asText("") : m.path(type).path("caption").asText("");
        return person("[Changed an earlier message]" + after("\n", text), "The customer changed an earlier message.");
    }

    private static Read unsupported(JsonNode m) {
        String kind = m.path("unsupported").path("type").asText("");
        String what = UNSUPPORTED.getOrDefault(kind, "");
        return unreadable("[WhatsApp did not share this message with the store" + after(" - it was ", what) + "]");
    }

    private static Read choice(String label) {
        return label.isBlank() ? unreadable("[Button tap - WhatsApp did not say which]") : new Read(label, "NEW", null, null);
    }

    private static Read person(String body, String reason) {
        return new Read(body, "NEEDS_PERSON", reason, MessagingService.draft(body));
    }

    private static Read unreadable(String body) {
        return new Read(body, "NEEDS_PERSON", "Ask the customer to send it again as text or a photo.", ASK_AGAIN);
    }

    private static Read info(String body) {
        return new Read(body, "DONE", null, null);
    }

    private static String line(JsonNode n, String field) {
        return after("\n", n.path(field).asText(""));
    }

    private static String after(String before, String text) {
        return text == null || text.isBlank() ? "" : before + text.trim();
    }

    private static String first(JsonNode n, String a, String b) {
        String x = n.path(a).asText("");
        return x.isBlank() ? n.path(b).asText("") : x;
    }
}
