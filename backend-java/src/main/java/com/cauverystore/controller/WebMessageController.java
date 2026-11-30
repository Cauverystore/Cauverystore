package com.cauverystore.controller;

import com.cauverystore.service.MessagingService;
import com.cauverystore.service.RateLimiterService;
import com.cauverystore.util.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** "Talk to a person" in the website chat. The secret token travels in a header, never in the address. */
@RestController
@RequestMapping("/api/messages/web")
public class WebMessageController {
    private static final long HOUR = 3_600_000L;
    private final MessagingService messaging;
    private final RateLimiterService limiter;

    public WebMessageController(MessagingService messaging, RateLimiterService limiter) {
        this.messaging = messaging;
        this.limiter = limiter;
    }

    @PostMapping
    public ResponseEntity<?> send(@RequestHeader(value = "X-Chat-Token", required = false) String token,
                                  @RequestBody(required = false) Map<String, String> body, HttpServletRequest http) {
        String text = body == null || body.get("text") == null ? "" : body.get("text").trim();
        String clientId = body == null ? null : body.get("clientId");
        if (text.isEmpty()) return error(400, "Please write your message.");
        if (text.length() > 2000) return error(400, "Your message is too long. Please shorten it.");
        if (clientId == null || !clientId.matches("[A-Za-z0-9-]{8,64}")) return error(400, "Please try again.");
        String ip = ClientIp.of(http);
        if (token == null || token.isBlank()) {
            if (!limiter.allow("webmsg:start:" + ip, 5, HOUR)) return error(429, "Too many messages. Please try again later.");
            return ResponseEntity.ok(Map.of("token", messaging.startWeb(userId(), text, clientId)));
        }
        if (!limiter.allow("webmsg:send:" + ip, 40, HOUR)) return error(429, "Too many messages. Please try again later.");
        return messaging.sendWeb(token, userId(), text, clientId) ? ResponseEntity.ok(Map.of("ok", true)) : error(404, "This chat has ended.");
    }

    @GetMapping
    public ResponseEntity<?> list(@RequestHeader(value = "X-Chat-Token", required = false) String token, HttpServletRequest http) {
        if (!limiter.allow("webmsg:list:" + ClientIp.of(http), 1500, HOUR)) return error(429, "Please try again later.");
        List<Map<String, Object>> items = messaging.webMessages(token, userId());
        if (items == null) return error(404, "This chat has ended.");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("items", items));
    }

    private static Long userId() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getDetails() instanceof Long id ? id : null;
    }

    private static ResponseEntity<?> error(int status, String message) {
        return ResponseEntity.status(status).body(Map.of("error", message));
    }
}
