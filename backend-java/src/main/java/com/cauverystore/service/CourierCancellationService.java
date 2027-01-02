package com.cauverystore.service;

import com.cauverystore.entities.OrderTimeline;
import com.cauverystore.repository.OrderRepository;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Cancels the Shiprocket booking of an order that was cancelled in the store, so no courier
 * comes for the parcel and the shipping charge goes back to the Shiprocket wallet.
 *
 * It runs after the cancellation is saved and off the request thread: the customer's
 * cancellation and refund never wait for, or fail because of, Shiprocket. When Shiprocket
 * cannot or will not cancel (the parcel has been picked up, or it cannot be reached) the owner
 * is emailed, because the booking is then still live.
 */
@Component
public class CourierCancellationService {
    private static final Logger log = LoggerFactory.getLogger(CourierCancellationService.class);
    private static final int ATTEMPTS = 3;

    private final ShiprocketClient client;
    private final OrderRepository orderRepo;
    private final EmailService email;
    private final TransactionTemplate tx;
    private final String alertEmail;
    private final Executor worker;
    private final long retryDelayMs;

    @Autowired
    public CourierCancellationService(ShiprocketClient client, OrderRepository orderRepo, EmailService email,
                                      PlatformTransactionManager txManager,
                                      @Value("${store.alert-email:support@cauverystore.in}") String alertEmail) {
        this(client, orderRepo, email, txManager, alertEmail,
                Executors.newSingleThreadExecutor(r -> new Thread(r, "courier-cancel")), 5000);
    }

    CourierCancellationService(ShiprocketClient client, OrderRepository orderRepo, EmailService email,
                               PlatformTransactionManager txManager, String alertEmail,
                               Executor worker, long retryDelayMs) {
        this.client = client;
        this.orderRepo = orderRepo;
        this.email = email;
        this.tx = new TransactionTemplate(txManager);
        this.alertEmail = alertEmail;
        this.worker = worker;
        this.retryDelayMs = retryDelayMs;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onOrderCancelled(OrderCancelledEvent cancelled) {
        if (cancelled.shiprocketOrderId() == null) return;
        worker.execute(() -> cancelBooking(cancelled));
    }

    private void cancelBooking(OrderCancelledEvent cancelled) {
        String problem;
        try {
            problem = askShiprocket(cancelled.shiprocketOrderId());
        } catch (RuntimeException e) {
            problem = String.valueOf(e.getMessage());
        }
        if (problem != null) {
            log.warn("Shiprocket booking of cancelled order {} is still live: {}", cancelled.orderId(), problem);
            alertOwner(cancelled, problem);
            return;
        }
        log.info("Shiprocket booking of cancelled order {} cancelled", cancelled.orderId());
        try {
            tx.executeWithoutResult(s -> orderRepo.findById(cancelled.orderId()).ifPresent(order -> {
                OrderTimeline t = new OrderTimeline();
                t.setOrder(order);
                t.setStatus("CANCELLED");
                t.setMessage("Courier booking cancelled");
                t.setTimestamp(LocalDateTime.now());
                order.getTimeline().add(t);
            }));
        } catch (RuntimeException e) {
            log.warn("Could not note the courier cancellation on order {}: {}", cancelled.orderId(), e.getMessage());
        }
    }

    /** Null when Shiprocket accepted it, otherwise why not. Asking twice is safe: Shiprocket acknowledges a repeat. */
    private String askShiprocket(Long shiprocketOrderId) {
        for (int attempt = 1; ; attempt++) {
            try {
                JsonNode answer = client.post("/orders/cancel", Map.of("ids", List.of(shiprocketOrderId)));
                int code = Math.max(answer.path("status_code").asInt(0), answer.path("status").asInt(0));
                return code >= 400 ? answer.path("message").asText(answer.path("error_msg").asText("refused")) : null;
            } catch (ShiprocketClient.ShiprocketException e) {
                boolean worthRetrying = e.getStatus() == 0 || e.getStatus() == 429 || e.getStatus() >= 500;
                if (!worthRetrying || attempt == ATTEMPTS) return e.getMessage();
                try {
                    Thread.sleep(retryDelayMs * attempt);
                } catch (InterruptedException stop) {
                    Thread.currentThread().interrupt();
                    return e.getMessage();
                }
            }
        }
    }

    private void alertOwner(OrderCancelledEvent cancelled, String problem) {
        if (alertEmail == null || alertEmail.isBlank()) return;
        String tracking = cancelled.trackingNumber() == null || cancelled.trackingNumber().isBlank()
                ? "" : " (tracking " + cancelled.trackingNumber() + ")";
        try {
            email.sendOwnerAlert(alertEmail,
                    "Cancel the courier for order #" + cancelled.orderId() + " by hand",
                    "Order #" + cancelled.orderId() + " was cancelled in the store, but Shiprocket did not cancel its booking"
                            + tracking + ". Please cancel it in Shiprocket, and do not hand over the parcel. "
                            + "Shiprocket said: " + problem,
                    "/admin/orders", "Open orders");
        } catch (RuntimeException e) {
            log.error("Could not email about the live booking of order {}: {}", cancelled.orderId(), e.getMessage());
        }
    }

    @PreDestroy
    void finishPending() throws InterruptedException {
        if (worker instanceof ExecutorService pool) {
            pool.shutdown();
            pool.awaitTermination(20, TimeUnit.SECONDS);
        }
    }
}
