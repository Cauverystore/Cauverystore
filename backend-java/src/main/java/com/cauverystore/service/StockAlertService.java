package com.cauverystore.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Emails the store owner when an order leaves the last piece of a size, or sells it out.
 *
 * Runs only after the order is saved, so an order that fails halfway never raises a false alarm,
 * and a problem here can never undo the order.
 */
@Component
public class StockAlertService {
    private static final Logger log = LoggerFactory.getLogger(StockAlertService.class);

    private final EmailService email;
    private final String alertEmail;
    private final int lowLevel;

    public StockAlertService(EmailService email,
                             @Value("${store.alert-email:support@cauverystore.in}") String alertEmail,
                             @Value("${stock.alert.level:1}") int lowLevel) {
        this.email = email;
        this.alertEmail = alertEmail;
        this.lowLevel = lowLevel;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onStockSold(StockSoldEvent sold) {
        if (alertEmail == null || alertEmail.isBlank()) return;
        if (sold.left() > lowLevel && sold.left() > 0) return;
        try {
            String item = sold.productName() + (sold.size() == null ? "" : " - " + sold.size());
            if (sold.left() <= 0) {
                email.sendOwnerAlert(alertEmail, "Sold out: " + item,
                        "The last piece has just been ordered, so shoppers can no longer buy it. "
                                + "Add stock when you have more, and check any scheduled posts that show it.",
                        "/admin/products", "Open products");
            } else {
                email.sendOwnerAlert(alertEmail, "Only " + sold.left() + " left: " + item,
                        "An order has just brought this down to " + sold.left()
                                + (sold.left() == 1 ? " piece." : " pieces.") + " Order more if you want to keep selling it.",
                        "/admin/products", "Open products");
            }
        } catch (RuntimeException e) {
            log.error("Could not send the stock alert for product {}: {}", sold.productId(), e.getMessage());
        }
    }
}
