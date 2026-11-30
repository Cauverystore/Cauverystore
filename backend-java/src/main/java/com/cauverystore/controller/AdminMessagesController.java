package com.cauverystore.controller;

import com.cauverystore.entities.Conversation;
import com.cauverystore.entities.ConversationMessage;
import com.cauverystore.repository.ConversationMessageRepository;
import com.cauverystore.repository.ConversationRepository;
import com.cauverystore.repository.InboundEmailRepository;
import com.cauverystore.service.AuditService;
import com.cauverystore.service.ChannelGateway;
import com.cauverystore.service.MessagingService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

/** Admin -> Messages. */
@RestController
@RequestMapping("/api/admin/messages")
@PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
public class AdminMessagesController {
    private final ConversationRepository conversations;
    private final ConversationMessageRepository messages;
    private final InboundEmailRepository emails;
    private final MessagingService messaging;
    private final ChannelGateway gateway;
    private final AuditService audit;

    public AdminMessagesController(ConversationRepository conversations, ConversationMessageRepository messages, InboundEmailRepository emails,
                                   MessagingService messaging, ChannelGateway gateway, AuditService audit) {
        this.conversations = conversations;
        this.messages = messages;
        this.emails = emails;
        this.messaging = messaging;
        this.gateway = gateway;
        this.audit = audit;
    }

    @GetMapping
    public Map<String, Object> list(@RequestParam(required = false) String channel, @RequestParam(required = false) String status,
                                    @RequestParam(defaultValue = "0") int page) {
        Page<Conversation> p = conversations.search(filter(channel), filter(status), PageRequest.of(Math.max(0, page), 30));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("items", p.getContent().stream().map(AdminMessagesController::view).toList());
        out.put("page", p.getNumber());
        out.put("totalPages", p.getTotalPages());
        out.put("waiting", conversations.countByStatus(Conversation.NEEDS_PERSON));
        out.put("unread", conversations.countByUnreadCountGreaterThan(0));
        out.put("unreadEmails", emails.countByReadFalse());
        out.put("live", messaging.isLive());
        return out;
    }

    /** Whether each channel is set up and working. Shows no keys. */
    @GetMapping("/channels")
    public List<Map<String, Object>> channels() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String c : ChannelGateway.CHANNELS) {
            ConversationMessage failed = messages.findFirstByChannelAndStatusOrderByIdDesc(c, "FAILED");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("channel", c);
            m.put("configured", gateway.isConfigured(c));
            m.put("lastReceivedAt", instant(conversations.lastInbound(c)));
            m.put("lastError", failed == null ? null : failed.getReason());
            m.put("lastErrorAt", failed == null ? null : instant(failed.getCreatedAt()));
            out.add(m);
        }
        return out;
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> get(@PathVariable Long id) {
        Conversation c = conversations.findById(id).orElse(null);
        if (c == null) return ResponseEntity.notFound().build();
        List<ConversationMessage> list = new ArrayList<>(messages.findByConversationIdOrderByIdDesc(id, PageRequest.of(0, 200)));
        Collections.reverse(list);
        messaging.markRead(id);
        return ResponseEntity.ok(Map.of("conversation", view(c), "messages", list.stream().map(AdminMessagesController::message).toList()));
    }

    @PostMapping("/{id}/reply")
    public ResponseEntity<?> reply(@PathVariable Long id, @RequestBody Map<String, String> body, Principal who) {
        try {
            return ResponseEntity.ok(message(messaging.reply(id, body.get("text"), name(who))));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(409).body(Map.of("error", e.getMessage()));
        }
    }

    @PutMapping("/{id}/status")
    public ResponseEntity<?> status(@PathVariable Long id, @RequestBody Map<String, String> body) {
        if (!conversations.existsById(id)) return ResponseEntity.notFound().build();
        try {
            messaging.setStatus(id, body.get("status"));
            return ResponseEntity.ok(Map.of("ok", true));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id, Principal who) {
        if (!conversations.existsById(id)) return ResponseEntity.notFound().build();
        messaging.delete(id);
        audit.log(null, name(who), "MESSAGE_CONVERSATION_DELETED", "Conversation", id, null, null);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/telegram/connect")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<?> connectTelegram(Principal who) {
        try {
            String url = gateway.connectTelegram();
            audit.log(null, name(who), "MESSAGE_TELEGRAM_CONNECTED", "Channel", null, url, null);
            return ResponseEntity.ok(Map.of("url", url));
        } catch (ChannelGateway.SendException e) {
            return ResponseEntity.status(409).body(Map.of("error", e.getMessage()));
        }
    }

    private static Map<String, Object> view(Conversation c) {
        Map<String, Object> m = new LinkedHashMap<>();
        String id = c.getExternalId();
        m.put("id", c.getId());
        m.put("channel", c.getChannel());
        m.put("name", c.getCustomerName() == null || c.getCustomerName().isBlank()
                ? "Customer " + id.substring(Math.max(0, id.length() - 4)) : c.getCustomerName());
        m.put("phone", ChannelGateway.WHATSAPP.equals(c.getChannel()) ? "+" + id : null);
        m.put("userId", c.getUserId());
        m.put("status", c.getStatus());
        m.put("unread", c.getUnreadCount());
        m.put("preview", c.getLastPreview());
        m.put("lastMessageAt", instant(c.getLastMessageAt()));
        m.put("windowClosed", MessagingService.windowClosed(c));
        return m;
    }

    private static Map<String, Object> message(ConversationMessage x) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", x.getId());
        m.put("author", x.getAuthor());
        m.put("body", x.getBody());
        m.put("status", x.getStatus());
        m.put("reason", x.getReason());
        m.put("suggestion", x.getSuggestion());
        m.put("createdAt", instant(x.getCreatedAt()));
        return m;
    }

    /** An exact moment, so the page can show India time whatever clock the server uses. */
    private static String instant(LocalDateTime t) {
        return t == null ? null : t.atZone(ZoneId.systemDefault()).toInstant().toString();
    }

    private static String name(Principal p) {
        return p == null ? "admin" : p.getName();
    }

    private static String filter(String s) {
        return s == null || s.isBlank() ? null : s.toUpperCase(Locale.ROOT);
    }
}
