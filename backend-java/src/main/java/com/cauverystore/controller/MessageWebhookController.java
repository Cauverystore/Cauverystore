package com.cauverystore.controller;

import com.cauverystore.service.ChannelGateway;
import com.cauverystore.service.MessagingService;
import com.fasterxml.jackson.core.JsonProcessingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;

/** Where Telegram and Meta deliver customers' messages. Every call must carry a valid secret or signature. */
@RestController
public class MessageWebhookController {
    private static final Logger log = LoggerFactory.getLogger(MessageWebhookController.class);
    private static final int MAX_BYTES = 4_000_000;
    private final ChannelGateway gateway;
    private final MessagingService messaging;

    public MessageWebhookController(ChannelGateway gateway, MessagingService messaging) {
        this.gateway = gateway;
        this.messaging = messaging;
    }

    @PostMapping("/api/messages/telegram")
    public ResponseEntity<String> telegram(@RequestHeader(value = "X-Telegram-Bot-Api-Secret-Token", required = false) String secret,
                                           @RequestBody(required = false) byte[] body) {
        if (!gateway.isConfigured(ChannelGateway.TELEGRAM)) return ResponseEntity.status(503).body("not configured");
        if (!gateway.telegramSecretValid(secret)) return ResponseEntity.status(401).body("invalid");
        return take(body, () -> messaging.receiveTelegram(new String(body, StandardCharsets.UTF_8)));
    }

    /** Meta's one-time check when the webhook is added. */
    @GetMapping(value = "/api/messages/meta", produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> verify(@RequestParam(value = "hub.mode", required = false) String mode,
                                         @RequestParam(value = "hub.verify_token", required = false) String token,
                                         @RequestParam(value = "hub.challenge", required = false) String challenge) {
        boolean ok = "subscribe".equals(mode) && gateway.metaVerifyTokenValid(token)
                && challenge != null && challenge.matches("[A-Za-z0-9_-]{1,100}");
        return ok ? ResponseEntity.ok(challenge) : ResponseEntity.status(403).body("invalid");
    }

    @PostMapping("/api/messages/meta")
    public ResponseEntity<String> meta(@RequestHeader(value = "X-Hub-Signature-256", required = false) String signature,
                                       @RequestBody(required = false) byte[] body) {
        if (!gateway.metaReady()) return ResponseEntity.status(503).body("not configured");
        if (!gateway.metaSignatureValid(signature, body)) return ResponseEntity.status(401).body("invalid");
        return take(body, () -> messaging.receiveMeta(body));
    }

    private interface Work {
        void run() throws Exception;
    }

    private static ResponseEntity<String> take(byte[] body, Work work) {
        if (body == null || body.length == 0 || body.length > MAX_BYTES) return ResponseEntity.badRequest().body("bad size");
        try {
            work.run();
            return ResponseEntity.ok("ok");
        } catch (JsonProcessingException e) {
            return ResponseEntity.badRequest().body("not JSON");
        } catch (Exception e) {
            // 5xx makes them deliver it again later; repeats are ignored by message id.
            log.error("Message not recorded: {}", e.getMessage(), e);
            return ResponseEntity.status(500).body("not recorded");
        }
    }
}
