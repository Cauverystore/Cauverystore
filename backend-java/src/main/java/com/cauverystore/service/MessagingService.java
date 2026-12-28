package com.cauverystore.service;

import com.cauverystore.entities.Conversation;
import com.cauverystore.entities.ConversationMessage;
import com.cauverystore.entities.Faq;
import com.cauverystore.entities.User;
import com.cauverystore.repository.ConversationMessageRepository;
import com.cauverystore.repository.ConversationRepository;
import com.cauverystore.repository.FaqRepository;
import com.cauverystore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * Admin -> Messages: customers' messages from the website chat, Telegram, WhatsApp, Instagram and
 * Facebook in one place.
 *
 * Simple questions are answered by fixed rules, never generated text, and only when
 * MESSAGES_AUTOREPLY_LIVE=true. Anything else waits for a person with a draft. These channels do
 * not prove who the customer is, so order details are never sent: the customer is asked to sign in.
 */
@Service
public class MessagingService {
    private static final Logger log = LoggerFactory.getLogger(MessagingService.class);
    private static final int MAX_AUTO_PER_DAY = 5;
    private static final int BATCH = 25;
    /** "Person", "human" and so on: the customer is asking for a person, so the rules stay quiet. */
    private static final Pattern ASKS_FOR_PERSON = Pattern.compile(
            "\\b(person|human|agent|representative|executive|stop|unsubscribe|call me|speak to|talk to)\\b", Pattern.CASE_INSENSITIVE);
    static final String ORDER_ANSWER = "To protect your details, we do not share order information in this chat. "
            + "Please sign in at https://cauverystore.in/orders to see your order status and tracking.";
    static final String GREETING = "Hello! You have reached Cauvery Store. Please write your question here.";

    record Plan(String status, String reason, String text) {}

    private final ConversationRepository conversations;
    private final ConversationMessageRepository messages;
    private final FaqRepository faqs;
    private final UserRepository users;
    private final ChannelGateway gateway;
    private final EmailService email;
    private final AuditService audit;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final SecureRandom random = new SecureRandom();

    @Value("${messages.autoreply.live:false}") boolean live;
    @Value("${messages.notify-email:}") String notifyEmail;

    public MessagingService(ConversationRepository conversations, ConversationMessageRepository messages, FaqRepository faqs,
                            UserRepository users, ChannelGateway gateway, EmailService email, AuditService audit,
                            ObjectMapper json, PlatformTransactionManager transactions) {
        this.conversations = conversations;
        this.messages = messages;
        this.faqs = faqs;
        this.users = users;
        this.gateway = gateway;
        this.email = email;
        this.audit = audit;
        this.json = json;
        this.tx = new TransactionTemplate(transactions);
    }

    // ------------------------------------------------------------ receiving

    /** A verified Telegram update. Only private chats with people are kept. */
    public void receiveTelegram(String raw) throws Exception {
        JsonNode m = json.readTree(raw).path("message");
        JsonNode from = m.path("from");
        if (!"private".equals(m.path("chat").path("type").asText()) || from.path("is_bot").asBoolean(false)) return;
        String chat = m.path("chat").path("id").asText("");
        String id = m.path("message_id").asText("");
        if (chat.isBlank() || id.isBlank()) return;
        String name = (from.path("first_name").asText("") + " " + from.path("last_name").asText("")).trim();
        String text = m.path("text").asText(m.path("caption").asText(""));
        receive(ChannelGateway.TELEGRAM, chat, name, chat + ":" + id, text, !m.hasNonNull("text"), null);
    }

    /** A verified Meta delivery: WhatsApp, Instagram or Facebook. One delivery can hold many messages. */
    public void receiveMeta(byte[] raw) throws Exception {
        JsonNode root = json.readTree(raw);
        String object = root.path("object").asText("");
        for (JsonNode entry : root.path("entry")) {
            if ("whatsapp_business_account".equals(object)) {
                for (JsonNode change : entry.path("changes")) whatsApp(change.path("value"));
            } else if ("instagram".equals(object) || "page".equals(object)) {
                String channel = "instagram".equals(object) ? ChannelGateway.INSTAGRAM : ChannelGateway.FACEBOOK;
                if (!gateway.isOurPage(channel, entry.path("id").asText(""))) continue;
                for (JsonNode e : entry.path("messaging")) {
                    JsonNode m = e.path("message");
                    // Echoes are the store's own messages; deleted ones have nothing to read.
                    if (!m.isObject() || m.path("is_echo").asBoolean(false) || m.path("is_deleted").asBoolean(false)) continue;
                    receive(channel, e.path("sender").path("id").asText(""), "", m.path("mid").asText(""),
                            m.path("text").asText(""), m.path("attachments").size() > 0 || !m.hasNonNull("text"), null);
                }
            }
        }
    }

    private void whatsApp(JsonNode value) {
        if (!gateway.isOurWhatsApp(value.path("metadata").path("phone_number_id").asText(""))) return;
        for (JsonNode m : value.path("messages")) {
            String type = m.path("type").asText("");
            if ("system".equals(type)) {
                userChanged(m.path("system"));
                continue;
            }
            // A customer with a WhatsApp username may hide their number: then only their user id (BSUID) is sent.
            String phone = m.path("from").asText("");
            String userId = m.path("from_user_id").asText("");
            String name = "";
            for (JsonNode c : value.path("contacts")) {
                boolean same = (!phone.isEmpty() && phone.equals(c.path("wa_id").asText("")))
                        || (!userId.isEmpty() && userId.equals(c.path("user_id").asText("")));
                if (!same) continue;
                if (userId.isEmpty()) userId = c.path("user_id").asText("");
                name = c.path("profile").path("name").asText("");
                String username = c.path("profile").path("username").asText("");
                if (name.isBlank() && !username.isBlank()) name = "@" + username;
            }
            String from = whatsAppSender(phone, userId);
            if (from.isEmpty()) continue;
            String messageId = m.path("id").asText("");
            Media media = whatsAppMedia(m, type);
            if ("text".equals(type) || media != null) {
                String text = media == null ? m.path("text").path("body").asText("") : m.path(type).path("caption").asText("");
                receive(ChannelGateway.WHATSAPP, from, name, messageId, text + WhatsAppContent.origin(m), media != null, media);
            } else {
                receiveOther(from, name, messageId, m);
            }
            if (!userId.isEmpty() && userId.length() <= 140) {
                String uid = userId;
                tx.executeWithoutResult(t -> conversations.rememberWaUserId(ChannelGateway.WHATSAPP, from, uid));
            }
        }
        for (JsonNode s : value.path("statuses")) {
            if (!"failed".equals(s.path("status").asText(""))) continue;
            String why = "WhatsApp could not deliver it: " + s.path("errors").path(0).path("title").asText("unknown reason");
            tx.executeWithoutResult(t -> messages.markFailed(ChannelGateway.WHATSAPP, s.path("id").asText(""), clip(why, 250)));
        }
    }

    /**
     * Which chat a WhatsApp message belongs to: the phone number when WhatsApp shares it, otherwise the chat
     * already linked to the customer's user id, otherwise the user id itself.
     */
    String whatsAppSender(String phone, String userId) {
        if (!phone.isBlank()) return phone;
        if (userId.isBlank()) return "";
        return conversations.findFirstByChannelAndWaUserId(ChannelGateway.WHATSAPP, userId)
                .map(Conversation::getExternalId).orElse(userId);
    }

    /** WhatsApp says a customer's user id (and maybe number) changed: keep their chat and send replies to the new one. */
    void userChanged(JsonNode s) {
        String kind = s.path("type").asText("");
        if (!"user_changed_user_id".equals(kind) && !"user_changed_number".equals(kind)) return;
        String before = s.path("previous_user_id").asText("");
        String now = s.path("user_id").asText("");
        String phone = s.path("wa_id").asText("");
        if (before.isBlank() || now.isBlank() || now.length() > 140) return;
        tx.executeWithoutResult(t -> conversations.findFirstByChannelAndWaUserId(ChannelGateway.WHATSAPP, before).ifPresent(c -> {
            c.setWaUserId(now);
            String target = !phone.isBlank() ? phone : before.equals(c.getExternalId()) ? now : null;
            if (target != null && target.length() <= 100 && !target.equals(c.getExternalId())
                    && conversations.findByChannelAndExternalId(ChannelGateway.WHATSAPP, target).isEmpty()) {
                c.setExternalId(target);
            }
            conversations.save(c);
        }));
    }

    /** A photo, file, voice note or video the store can fetch later from WhatsApp, shown in the desk. */
    public record Media(String id, String type, String name) {}

    private static final Map<String, String> MEDIA_LABEL = Map.of(
            "image", "Photo", "document", "File", "audio", "Voice note or audio", "video", "Video", "sticker", "Sticker");
    private static final Pattern MEDIA_ID = Pattern.compile("[0-9]{1,40}");

    static Media whatsAppMedia(JsonNode m, String type) {
        if (!MEDIA_LABEL.containsKey(type)) return null;
        String id = m.path(type).path("id").asText("");
        if (!MEDIA_ID.matcher(id).matches()) return null;
        String file = clean(m.path(type).path("filename").asText(""));
        return new Media(id, type, file.isBlank() ? null : clip(file, 200));
    }

    static String mediaLabel(String channel, Media media) {
        if (media != null) {
            String what = MEDIA_LABEL.get(media.type());
            return "[" + what + (media.name() != null ? ": " + media.name() : "") + " - see below]";
        }
        return "[Photo, file or other attachment - open it in " + label(channel) + "]";
    }

    private void receive(String channel, String sender, String name, String messageId, String text, boolean hasMedia, Media media) {
        if (sender.isBlank() || messageId.isBlank() || sender.length() > 100 || messageId.length() > 250) return;
        String body = clean(text);
        if (hasMedia) {
            body = (mediaLabel(channel, media) + " " + body).trim();
            save(channel, sender, name, null, messageId, body, "NEEDS_PERSON", "It has an attachment.", draft(body), media);
        } else {
            save(channel, sender, name, null, messageId, body, "NEW", null, null, null);
        }
    }

    /** Locations, contacts, buttons, orders and every other WhatsApp type, written out as text. */
    private void receiveOther(String from, String name, String messageId, JsonNode m) {
        if (messageId.isBlank() || from.length() > 100 || messageId.length() > 250) return;
        WhatsAppContent.Read r = WhatsAppContent.read(m);
        // Type only, never the contents: it shows what is still missing without putting customer details in the log.
        log.info("WhatsApp message type {} {}", logSafe(m.path("type").asText("")), logSafe(m.path("unsupported").path("type").asText("")));
        String body = clean(r.body() + WhatsAppContent.origin(m));
        save(ChannelGateway.WHATSAPP, from, name, null, messageId, body, r.status(), r.reason(), r.draft(), null);
    }

    private static String logSafe(String s) {
        return clip(s.replaceAll("[^a-zA-Z0-9_]", ""), 40);
    }

    private void save(String channel, String sender, String name, Long userId, String messageId, String body,
                      String status, String reason, String draft, Media media) {
        for (int attempt = 0; ; attempt++) {
            try {
                Conversation c = tx.execute(t -> saveOnce(channel, sender, name, userId, messageId, body, status, reason, draft, media));
                if (c != null && "NEEDS_PERSON".equals(status)) notifyOwner(c);
                return;
            } catch (DataIntegrityViolationException e) {
                // Two messages raced to start the same conversation, or it is a repeat: the retry sorts it out.
                if (attempt >= 2) throw e;
            }
        }
    }

    private Conversation saveOnce(String channel, String sender, String name, Long userId, String messageId, String body,
                                  String status, String reason, String draft, Media media) {
        if (messages.existsByChannelAndExternalId(channel, messageId)) return null;
        Conversation c = conversations.findByChannelAndExternalId(channel, sender).orElse(null);
        if (c == null) {
            c = new Conversation();
            c.setChannel(channel);
            c.setExternalId(sender);
            c.setUserId(userId);
            c.setCustomerName(clip(clean(name), 200));
            c = conversations.saveAndFlush(c);
        } else if (!clean(name).isBlank()) {
            // The first message may have come without a name.
            conversations.fillName(c.getId(), clip(clean(name), 200));
        }
        ConversationMessage m = new ConversationMessage();
        m.setConversationId(c.getId());
        m.setChannel(channel);
        m.setExternalId(messageId);
        m.setAuthor(ConversationMessage.CUSTOMER);
        m.setBody(body);
        m.setStatus(status);
        m.setReason(reason);
        m.setSuggestion(draft);
        if (media != null) {
            m.setMediaId(media.id());
            m.setMediaType(media.type());
            m.setMediaName(media.name());
        }
        messages.saveAndFlush(m);
        conversations.recordInbound(c.getId(), preview(body), LocalDateTime.now());
        if ("NEEDS_PERSON".equals(status)) conversations.setStatus(c.getId(), Conversation.NEEDS_PERSON);
        return c;
    }

    // ------------------------------------------------------------ website chat

    /** The visitor asked for a person. Returns the secret token their browser keeps. */
    public String startWeb(Long userId, String text, String clientId) {
        byte[] b = new byte[32];
        random.nextBytes(b);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        User u = userId == null ? null : users.findById(userId).orElse(null);
        String name = u == null ? "Website visitor" : u.getFullName() == null || u.getFullName().isBlank() ? "Signed-in shopper" : u.getFullName();
        web(sha256(token), name, u == null ? null : u.getId(), text, clientId);
        return token;
    }

    public boolean sendWeb(String token, Long userId, String text, String clientId) {
        Conversation c = webConversation(token, userId);
        if (c == null) return false;
        web(c.getExternalId(), c.getCustomerName(), c.getUserId(), text, clientId);
        return true;
    }

    private void web(String sender, String name, Long userId, String text, String clientId) {
        // They asked for a person, so the rules never answer here.
        save(ChannelGateway.WEB, sender, name, userId, sender.substring(0, 32) + ":" + clientId, clean(text),
                "NEEDS_PERSON", "The visitor asked for a person in the website chat.", draft(text), null);
    }

    /** Null when the token is unknown or the thread belongs to a different signed-in shopper. */
    public List<Map<String, Object>> webMessages(String token, Long userId) {
        Conversation c = webConversation(token, userId);
        if (c == null) return null;
        List<ConversationMessage> list = new ArrayList<>(messages.findByConversationIdOrderByIdDesc(c.getId(), PageRequest.of(0, 100)));
        Collections.reverse(list);
        List<Map<String, Object>> out = new ArrayList<>();
        for (ConversationMessage m : list) {
            boolean customer = ConversationMessage.CUSTOMER.equals(m.getAuthor());
            if (!customer && !"SENT".equals(m.getStatus())) continue;
            out.add(Map.of("id", m.getId(), "from", customer ? "user" : "person", "text", m.getBody() == null ? "" : m.getBody()));
        }
        return out;
    }

    private Conversation webConversation(String token, Long userId) {
        if (token == null || token.length() < 40 || token.length() > 60) return null;
        Conversation c = conversations.findByChannelAndExternalId(ChannelGateway.WEB, sha256(token)).orElse(null);
        if (c == null || (c.getUserId() != null && !c.getUserId().equals(userId))) return null;
        return c;
    }

    // ------------------------------------------------------------ automatic replies

    @Scheduled(initialDelayString = "${messages.autoreply.first-check-ms:60000}", fixedDelayString = "${messages.autoreply.check-ms:15000}")
    public void scheduled() {
        try {
            sweep();
        } catch (Exception e) {
            log.warn("Message reply check failed: {}", e.getMessage());
        }
    }

    /** Handles each new message once; the claim stops a second server from answering too. */
    public int sweep() {
        if (!running.compareAndSet(false, true)) return 0;
        int done = 0;
        try {
            // Left half-handled by a restart: it may already have been answered, so a person checks it.
            for (ConversationMessage m : messages.findByAuthorAndStatusOrderByIdAsc(ConversationMessage.CUSTOMER, "WORKING", PageRequest.of(0, BATCH))) {
                if (m.getCreatedAt() == null || m.getCreatedAt().isAfter(LocalDateTime.now().minusMinutes(30))) continue;
                needsPerson(m, "The store restarted while handling this. Check whether it was answered.");
            }
            for (ConversationMessage m : messages.findByAuthorAndStatusOrderByIdAsc(ConversationMessage.CUSTOMER, "NEW", PageRequest.of(0, BATCH))) {
                Integer claimed = tx.execute(t -> messages.claim(m.getId()));
                if (claimed == null || claimed != 1) continue;
                try {
                    handle(m);
                } catch (Exception e) {
                    log.warn("Could not handle message {}: {}", m.getId(), e.getMessage());
                    needsPerson(m, "The store could not prepare a reply.");
                }
                done++;
            }
            return done;
        } finally {
            running.set(false);
        }
    }

    private void needsPerson(ConversationMessage m, String reason) {
        tx.executeWithoutResult(t -> {
            messages.record(m.getId(), "NEEDS_PERSON", reason, null);
            conversations.setStatus(m.getConversationId(), Conversation.NEEDS_PERSON);
        });
        conversations.findById(m.getConversationId()).ifPresent(this::notifyOwner);
    }

    private void handle(ConversationMessage m) {
        Conversation c = conversations.findById(m.getConversationId()).orElse(null);
        if (c == null) return;
        Plan p = plan(m, c);
        if ("ANSWERED".equals(p.status()) && !live) p = new Plan("PREVIEW", p.reason(), p.text());
        if ("ANSWERED".equals(p.status())) {
            ConversationMessage sent = deliver(c, ConversationMessage.BOT, p.text());
            if (!"SENT".equals(sent.getStatus())) p = new Plan("NEEDS_PERSON", "The automatic reply was not sent. " + sent.getReason(), p.text());
        }
        Plan end = p;
        boolean waiting = !"ANSWERED".equals(end.status());
        tx.executeWithoutResult(t -> {
            messages.record(m.getId(), end.status(), clip(end.reason(), 250), end.text());
            if (waiting) conversations.setStatus(c.getId(), Conversation.NEEDS_PERSON);
        });
        audit.log(null, "system", "MESSAGE_AUTO_" + end.status(), "Conversation", c.getId(), clip(end.reason(), 200), null);
        if (waiting) notifyOwner(c);
    }

    /** Decides only; sends nothing. ANSWERED means safe to send. */
    Plan plan(ConversationMessage m, Conversation c) {
        String text = m.getBody() == null ? "" : m.getBody().trim();
        LocalDateTime now = LocalDateTime.now();
        if (text.isBlank()) return person("It has no text to read.", text);
        if (m.getCreatedAt() != null && m.getCreatedAt().isBefore(now.minusHours(1)))
            return person("It waited too long for an automatic reply.", text);
        if (messages.countByConversationIdAndAuthorAndCreatedAtAfter(c.getId(), ConversationMessage.PERSON, now.minusHours(24)) > 0)
            return person("A person is already talking to this customer.", text);
        // In preview every answer waits for you, so this rule would hide the later previews.
        if (live && Conversation.NEEDS_PERSON.equals(c.getStatus())) return person("This customer is already waiting for a person.", text);
        if (messages.countByConversationIdAndAuthorAndCreatedAtAfter(c.getId(), ConversationMessage.BOT, now.minusHours(24)) >= MAX_AUTO_PER_DAY)
            return person("This customer already had several automatic replies today.", text);
        if (SupportReplyService.words(text) > SupportReplyService.MAX_WORDS) return person("It is too long for an automatic reply.", text);
        if (SupportReplyService.NEEDS_A_PERSON.matcher(text).find()) return person("It may involve a refund, complaint, payment or similar.", text);
        if (ASKS_FOR_PERSON.matcher(text).find()) return person("The customer asked for a person, or asked to stop.", text);
        if (text.equals("/start")) return fit(c, "Greeting for a new Telegram chat.", GREETING);
        if (SupportReplyService.ORDER_STATUS.matcher(text).find()) return fit(c, "Asked to sign in for order status.", wrap(ORDER_ANSWER));
        Faq faq = SupportReplyService.bestFaq(text, faqs.findByActiveTrueOrderBySortOrder());
        if (faq == null) return person("The store has no clear answer to this.", text);
        return fit(c, "Answered from the FAQ: " + clip(faq.getQuestion(), 120), wrap(faq.getAnswer().trim()));
    }

    private static Plan fit(Conversation c, String reason, String text) {
        return ChannelGateway.fits(c.getChannel(), text) ? new Plan("ANSWERED", reason, text)
                : new Plan("NEEDS_PERSON", "The answer is too long for this channel.", text);
    }

    private static Plan person(String reason, String text) {
        return new Plan("NEEDS_PERSON", reason, draft(text));
    }

    static String wrap(String answer) {
        return answer + "\n\nThis is an automatic reply. For help from our team, reply with the word PERSON.";
    }

    /** The email draft without its letter-style opening and ending, which read oddly in a chat. */
    static String draft(String text) {
        return SupportReplyService.draft(text).replace("Hello,\n\n", "Hello! ").replace("\n\nCauvery Store", "");
    }

    // ------------------------------------------------------------ sending

    /** A reply typed or approved by staff. */
    public ConversationMessage reply(Long conversationId, String text, String who) {
        Conversation c = conversations.findById(conversationId)
                .orElseThrow(() -> new IllegalArgumentException("This conversation no longer exists."));
        String body = clean(text).trim();
        if (body.isEmpty()) throw new IllegalArgumentException("Write a reply first.");
        if (!ChannelGateway.fits(c.getChannel(), body))
            throw new IllegalArgumentException("This reply is too long for " + label(c.getChannel()) + ". Please shorten it.");
        if (!gateway.isConfigured(c.getChannel())) throw new IllegalStateException(label(c.getChannel()) + " is not set up yet.");
        if (windowClosed(c)) throw new IllegalStateException("The customer last wrote more than 24 hours ago, so " + label(c.getChannel())
                + " does not allow a normal reply until they write again.");
        ConversationMessage sent = deliver(c, ConversationMessage.PERSON, body);
        audit.log(null, who, "MESSAGE_REPLY_" + sent.getStatus(), "Conversation", c.getId(), label(c.getChannel()), null);
        if (!"SENT".equals(sent.getStatus())) throw new IllegalStateException(sent.getReason());
        tx.executeWithoutResult(t -> {
            messages.markAnswered(c.getId());
            conversations.setStatus(c.getId(), Conversation.OPEN);
            conversations.markRead(c.getId());
        });
        return sent;
    }

    static final String FOLLOW_UP_BODY = "[Follow-up sent - it asks the customer to reply so the chat can continue]";
    static final int FOLLOW_UP_DAYS = 7;

    /** Past the 24-hour window but within a week of the customer's last message, and no follow-up delivered since then (a failed one can be retried). */
    public boolean canFollowUp(Conversation c) {
        return ChannelGateway.WHATSAPP.equals(c.getChannel()) && gateway.followUpReady() && windowClosed(c)
                && c.getLastInboundAt() != null && c.getLastInboundAt().isAfter(LocalDateTime.now().minusDays(FOLLOW_UP_DAYS))
                && messages.countByConversationIdAndAuthorAndStatusAndCreatedAtAfter(c.getId(), ConversationMessage.FOLLOW_UP, "SENT", c.getLastInboundAt()) == 0;
    }

    /** Sends the approved follow-up. When the customer answers it, normal replies are allowed again. */
    public ConversationMessage followUp(Long conversationId, String who) {
        Conversation c = conversations.findById(conversationId)
                .orElseThrow(() -> new IllegalArgumentException("This conversation no longer exists."));
        if (!ChannelGateway.WHATSAPP.equals(c.getChannel())) throw new IllegalStateException("Follow-ups are only for WhatsApp.");
        if (!gateway.followUpReady()) throw new IllegalStateException("The WhatsApp follow-up message is not set up yet.");
        if (!windowClosed(c)) throw new IllegalStateException("You can still reply normally, so no follow-up is needed.");
        if (!canFollowUp(c)) throw new IllegalStateException("A follow-up was already sent, or the customer last wrote more than "
                + FOLLOW_UP_DAYS + " days ago.");
        ConversationMessage sent = deliver(c, ConversationMessage.FOLLOW_UP, FOLLOW_UP_BODY,
                () -> gateway.sendWhatsAppFollowUp(c.getExternalId()));
        audit.log(null, who, "MESSAGE_FOLLOW_UP_" + sent.getStatus(), "Conversation", c.getId(), "WhatsApp", null);
        if (!"SENT".equals(sent.getStatus())) throw new IllegalStateException(sent.getReason());
        return sent;
    }

    public static boolean windowClosed(Conversation c) {
        return ChannelGateway.hasReplyWindow(c.getChannel())
                && (c.getLastInboundAt() == null || c.getLastInboundAt().isBefore(LocalDateTime.now().minusHours(24)));
    }

    /** Saved before sending and never retried by itself, so a customer cannot get the same reply twice. */
    private ConversationMessage deliver(Conversation c, String author, String text) {
        return deliver(c, author, text, () -> gateway.send(c.getChannel(), c.getExternalId(), text));
    }

    interface Sender {
        String send() throws ChannelGateway.SendException;
    }

    private ConversationMessage deliver(Conversation c, String author, String text, Sender sender) {
        ConversationMessage m = new ConversationMessage();
        m.setConversationId(c.getId());
        m.setChannel(c.getChannel());
        m.setAuthor(author);
        m.setBody(text);
        m.setStatus("SENDING");
        ConversationMessage saved = tx.execute(t -> messages.saveAndFlush(m));
        String status = "SENT", reason = null, externalId = null;
        try {
            externalId = sender.send();
        } catch (ChannelGateway.SendException e) {
            status = "FAILED";
            reason = clip(e.getMessage(), 250);
            log.warn("Message to {} not sent: {}", c.getChannel(), reason);
        }
        String s = status, r = reason, x = externalId;
        tx.executeWithoutResult(t -> {
            messages.finishSend(saved.getId(), s, r, x);
            if ("SENT".equals(s)) conversations.recordOutbound(c.getId(), preview(text), LocalDateTime.now());
        });
        saved.setStatus(s);
        saved.setReason(r);
        saved.setExternalId(x);
        return saved;
    }

    /** At most one email an hour per conversation, with no message text in it. */
    private void notifyOwner(Conversation c) {
        if (notifyEmail == null || notifyEmail.isBlank()) return;
        LocalDateTime now = LocalDateTime.now();
        Integer mine = tx.execute(t -> conversations.claimNotice(c.getId(), now, now.minusHours(1)));
        if (mine == null || mine != 1) return;
        email.sendSupportReply(notifyEmail.trim(), "A customer is waiting on " + label(c.getChannel()),
                "A customer wrote on " + label(c.getChannel()) + " and is waiting for a reply.\n\n"
                        + "Open the messages dashboard: https://cauverystore.in/messages-desk");
    }

    // ------------------------------------------------------------ housekeeping

    public void markRead(Long id) {
        tx.executeWithoutResult(t -> conversations.markRead(id));
    }

    static final int MAX_NAME = 80;

    /** The name shown on the desk, typed by staff. Blank removes it, so the customer's own name can fill it again. */
    public void rename(Long id, String name, String who) {
        String s = clean(name).replaceAll("[\\p{Cntrl}\\s]+", " ").trim();
        if (s.length() > MAX_NAME) throw new IllegalArgumentException("Please use a name of " + MAX_NAME + " characters or fewer.");
        tx.executeWithoutResult(t -> conversations.rename(id, s));
        audit.log(null, who, "MESSAGE_CONVERSATION_RENAMED", "Conversation", id, null, null);
    }

    public void setStatus(Long id, String status) {
        if (!Conversation.OPEN.equals(status) && !Conversation.CLOSED.equals(status)) throw new IllegalArgumentException("Unknown status.");
        tx.executeWithoutResult(t -> {
            if (Conversation.CLOSED.equals(status)) messages.markAnswered(id);
            conversations.setStatus(id, status);
        });
    }

    public void delete(Long id) {
        tx.executeWithoutResult(t -> {
            messages.deleteForConversation(id);
            conversations.deleteById(id);
        });
    }

    /** Called when a shopper deletes their account. */
    public void deleteForUser(Long userId) {
        for (Conversation c : conversations.findByUserId(userId)) delete(c.getId());
    }

    public boolean isLive() {
        return live;
    }

    public static String label(String channel) {
        return switch (channel) {
            case "WHATSAPP" -> "WhatsApp";
            case "TELEGRAM" -> "Telegram";
            case "INSTAGRAM" -> "Instagram";
            case "FACEBOOK" -> "Facebook";
            default -> "the website chat";
        };
    }

    static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** PostgreSQL cannot store the zero character. */
    private static String clean(String s) {
        return s == null ? "" : clip(s.replace("\u0000", ""), 8000);
    }

    private static String preview(String s) {
        return clip(s.replaceAll("\\s+", " ").trim(), 140);
    }

    private static String clip(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
