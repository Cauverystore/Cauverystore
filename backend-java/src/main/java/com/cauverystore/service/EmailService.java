package com.cauverystore.service;

import com.cauverystore.entities.Address;
import com.cauverystore.entities.Order;
import com.cauverystore.entities.OrderItem;
import com.cauverystore.entities.Refund;
import com.resend.Resend;
import com.resend.services.emails.model.CreateEmailOptions;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);

    @Value("${resend.api.key:}")
    private String apiKey;

    @Value("${resend.from.email:Cauvery Store <noreply@cauverystore.in>}")
    private String fromEmail;

    /** Where customers' replies go. Empty means replies go to the sender (noreply), i.e. nowhere. */
    @Value("${resend.reply-to:}")
    private String defaultReplyTo;

    private Resend resend;
    private boolean configured = false;

    /**
     * Sends run here rather than on the request thread.
     *
     * The HTML is still built by the caller (so lazily-loaded order and address data is read
     * inside the caller's transaction); only the network call to Resend is handed off. Two
     * threads keep us under Resend's default rate limit, and the bounded queue means a Resend
     * outage cannot pile up memory - overflow is logged and dropped, which matches how send
     * failures were already treated: no order should fail because an email did.
     */
    private final ThreadPoolExecutor sender = new ThreadPoolExecutor(
            2, 2, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(500),
            runnable -> {
                Thread t = new Thread(runnable, "email-sender");
                t.setDaemon(true);
                return t;
            },
            (runnable, executor) -> log.error("Email queue full, message dropped"));

    @PreDestroy
    void shutdown() {
        sender.shutdown();
        try {
            // Give queued mail a few seconds to leave before the container stops.
            sender.awaitTermination(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @PostConstruct
    void init() {
        if (apiKey != null && !apiKey.isEmpty() && !apiKey.contains("placeholder") && !apiKey.equals("re_placeholder")) {
            resend = new Resend(apiKey);
            configured = true;
        }

        // Said once, loudly, at startup. Every send failure after this point is logged and
        // swallowed - deliberately, because no order should fail because an email did - which
        // means a misconfigured mailer looks exactly like a working one until somebody notices
        // that no password reset has ever arrived. This is the only moment it can be announced
        // before the silence starts.
        if (!configured) {
            log.error("EMAIL DISABLED: no usable RESEND_API_KEY. Password resets, seller "
                    + "approvals and order confirmations will be logged and discarded, not sent.");
            return;
        }
        String domain = fromEmail == null || !fromEmail.contains("@")
                ? null
                : fromEmail.substring(fromEmail.indexOf('@') + 1).replace(">", "").trim();
        log.info("Email enabled, sending as {}. This only works if '{}' is a VERIFIED domain in "
                + "Resend - an unverified sender is rejected per message, and those rejections are "
                + "swallowed.", fromEmail, domain);
    }

    private static final String LOGO_URL = "https://cauverystore.in/images/logo.jpg";
    static final String TEAL = "#0E5C5C";
    static final String GOLD = "#C8A24B";
    static final String BEIGE = "#F5F1EA";
    static final String RED = "#D93A2A";

    /** Wraps body HTML with the standard branded header (logo + tagline) and footer divider. */
    static String wrapBranded(String bodyHtml) {
        return "<div style='font-family:Arial,sans-serif;max-width:600px;margin:0 auto;background:" + BEIGE + ";border-radius:8px;overflow:hidden;'>"
                + "<table role='presentation' width='100%' style='background:" + TEAL + ";'><tr><td style='padding:18px 24px;'>"
                + "<table role='presentation'><tr>"
                + "<td valign='middle' style='padding-right:12px;'><img src='" + LOGO_URL + "' alt='Cauvery Store' width='40' style='display:block;border-radius:4px;' /></td>"
                + "<td valign='middle'>"
                + "<div style='color:#ffffff;font-size:18px;font-weight:bold;'>Cauvery Store</div>"
                + "<div style='color:" + GOLD + ";font-size:11px;'>Everyday Essentials, Delivered</div>"
                + "</td></tr></table>"
                + "</td></tr></table>"
                + "<div style='padding:24px;background:#ffffff;'>" + bodyHtml + "</div>"
                + "<div style='height:4px;background:" + GOLD + ";'></div>"
                + "<div style='padding:12px 24px;font-size:11px;color:#6b7280;text-align:center;'>&copy; Cauvery Store</div>"
                + "</div>";
    }

    public void sendOtpEmail(String to, String otp) {
        String subject = "Your OTP for Password Reset - Cauvery Store";
        String body = "<h2 style='color:" + TEAL + ";margin-top:0;'>Password Reset OTP</h2>"
                + "<p style='color:#4b5563;font-size:14px;'>Use the following OTP to reset your password. This OTP is valid for 15 minutes.</p>"
                + "<div style='background:" + BEIGE + ";padding:20px;border-radius:6px;text-align:center;margin:20px 0;'>"
                + "<span style='font-size:32px;font-weight:bold;letter-spacing:8px;color:" + TEAL + ";'>" + otp + "</span></div>"
                + "<p style='color:#9ca3af;font-size:12px;'>If you did not request this, please ignore this email.</p>";
        send(to, subject, wrapBranded(body));
    }

    public void sendEmailVerificationOtp(String to, String otp) {
        String subject = "Verify Your Email - Cauvery Store";
        String body = "<h2 style='color:" + TEAL + ";margin-top:0;'>Verify Your Email</h2>"
                + "<p style='color:#4b5563;font-size:14px;'>Use the following code to verify your email address. This code is valid for 15 minutes.</p>"
                + "<div style='background:" + BEIGE + ";padding:20px;border-radius:6px;text-align:center;margin:20px 0;'>"
                + "<span style='font-size:32px;font-weight:bold;letter-spacing:8px;color:" + TEAL + ";'>" + otp + "</span></div>"
                + "<p style='color:#9ca3af;font-size:12px;'>If you did not request this, please ignore this email.</p>";
        send(to, subject, wrapBranded(body));
    }

    public void sendSellerApproved(String to, String businessName) {
        String subject = "Your Seller Account is Approved - Cauvery Store";
        String body = "<h2 style='color:" + TEAL + ";margin-top:0;'>Welcome on board!</h2>"
                + "<p style='color:#4b5563;font-size:14px;'>Congratulations! Your seller account for <strong>" + escape(businessName != null ? businessName : "your business")
                + "</strong> has been approved. You can now list products, manage inventory and track your compliance on the seller dashboard.</p>"
                + "<div style='text-align:center;margin:20px 0;'>"
                + "<a href='https://cauverystore.in/seller/dashboard' style='background:" + TEAL + ";color:#fff;padding:12px 24px;border-radius:6px;text-decoration:none;font-weight:bold;'>Go to Seller Dashboard</a></div>";
        send(to, subject, wrapBranded(body));
    }

    /** An invitation to work in a seller's account. The link carries a single-use token. */
    public void sendSellerInvitation(String to, String storeName, String roleName, String inviterName, String acceptUrl) {
        String store = escape(storeName != null && !storeName.isBlank() ? storeName : "a seller");
        String subject = "You're invited to join " + (storeName != null && !storeName.isBlank() ? storeName : "a seller") + " on Cauvery Store";
        String body = "<h2 style='color:" + TEAL + ";margin-top:0;'>Join the team at " + store + "</h2>"
                + "<p style='color:#4b5563;font-size:14px;'>" + escape(inviterName != null ? inviterName : "The store owner")
                + " has invited you to help run <strong>" + store + "</strong> on Cauvery Store as <strong>"
                + escape(roleName) + "</strong>.</p>"
                + "<p style='color:#4b5563;font-size:14px;'>Sign in or create an account with this email address ("
                + escape(to) + "), then accept the invitation. It works once and expires in 7 days.</p>"
                + "<div style='text-align:center;margin:20px 0;'>"
                + "<a href='" + acceptUrl + "' style='background:" + TEAL + ";color:#fff;padding:12px 24px;border-radius:6px;text-decoration:none;font-weight:bold;'>Accept invitation</a></div>"
                + "<p style='color:#9ca3af;font-size:12px;'>If you were not expecting this, ignore this email - nothing happens unless you accept.</p>";
        send(to, subject, wrapBranded(body));
    }

    public void sendSellerRejected(String to, String businessName, String reason) {
        String subject = "Update on Your Seller Application - Cauvery Store";
        String body = "<h2 style='color:" + RED + ";margin-top:0;'>Application Not Approved</h2>"
                + "<p style='color:#4b5563;font-size:14px;'>Thank you for applying to sell on Cauvery Store. Unfortunately your application for <strong>"
                + escape(businessName != null ? businessName : "your business") + "</strong> could not be approved."
                + (reason != null ? " Reason: <strong>" + escape(reason) + "</strong>" : "")
                + "</p><p style='color:#4b5563;font-size:14px;'>You can update your details and resubmit for review.</p>";
        send(to, subject, wrapBranded(body));
    }

    public void sendSellerSuspended(String to, String businessName, String reason) {
        String subject = "Your Seller Account Has Been Suspended - Cauvery Store";
        String body = "<h2 style='color:" + RED + ";margin-top:0;'>Selling Suspended</h2>"
                + "<p style='color:#4b5563;font-size:14px;'>Selling on <strong>"
                + escape(businessName != null ? businessName : "your business")
                + "</strong> has been suspended and your listings have been withdrawn from sale."
                + (reason != null ? " Reason: <strong>" + escape(reason) + "</strong>" : "")
                + "</p><p style='color:#4b5563;font-size:14px;'>Your account and registration remain "
                + "intact. Reply to this email if you believe this is a mistake.</p>";
        send(to, subject, wrapBranded(body));
    }

    public void sendSellerReinstated(String to, String businessName) {
        String subject = "Your Seller Account Has Been Reinstated - Cauvery Store";
        String body = "<h2 style='color:" + TEAL + ";margin-top:0;'>Selling Reinstated</h2>"
                + "<p style='color:#4b5563;font-size:14px;'>The suspension on <strong>"
                + escape(businessName != null ? businessName : "your business")
                + "</strong> has been lifted, and the listings it took down are back on sale.</p>"
                + "<div style='text-align:center;margin:20px 0;'>"
                + "<a href='https://cauverystore.in/seller/dashboard' style='background:" + TEAL
                + ";color:#fff;padding:12px 24px;border-radius:6px;text-decoration:none;font-weight:bold;'>Go to Seller Dashboard</a></div>";
        send(to, subject, wrapBranded(body));
    }

    public void sendAccountSuspended(String to, String name, String reason) {
        String subject = "Your Cauvery Store Account Has Been Suspended";
        String body = "<h2 style='color:" + RED + ";margin-top:0;'>Account Suspended</h2>"
                + "<p style='color:#4b5563;font-size:14px;'>Hello " + escape(name != null ? name : "there")
                + ", your Cauvery Store account has been suspended and you have been signed out."
                + (reason != null ? " Reason: <strong>" + escape(reason) + "</strong>" : "")
                + "</p><p style='color:#4b5563;font-size:14px;'>Orders you have already placed are "
                + "not affected. Reply to this email if you believe this is a mistake.</p>";
        send(to, subject, wrapBranded(body));
    }

    public void sendAccountReinstated(String to, String name) {
        String subject = "Your Cauvery Store Account Has Been Restored";
        String body = "<h2 style='color:" + TEAL + ";margin-top:0;'>Account Restored</h2>"
                + "<p style='color:#4b5563;font-size:14px;'>Hello " + escape(name != null ? name : "there")
                + ", the suspension on your Cauvery Store account has been lifted. You can sign in "
                + "again as usual.</p>";
        send(to, subject, wrapBranded(body));
    }

    /**
     * One message per stage of a return.
     *
     * A single method rather than six near-identical ones, because the only thing that varies is
     * the sentence - and six copies of the same branded wrapper is how they drift apart until
     * one of them says something the others do not.
     */
    public void sendReturnStageUpdate(String to, String returnId, String heading, String body) {
        String subject = heading + " - Return " + returnId + " - Cauvery Store";
        String html = "<h2 style='color:" + TEAL + ";margin-top:0;'>" + escape(heading) + "</h2>"
                + "<p style='color:#4b5563;font-size:14px;'>Return <strong>" + escape(returnId) + "</strong></p>"
                + "<p style='color:#4b5563;font-size:14px;'>" + escape(body) + "</p>"
                + "<div style='text-align:center;margin:20px 0;'>"
                + "<a href='https://cauverystore.in/orders' style='background:" + TEAL
                + ";color:#fff;padding:12px 24px;border-radius:6px;text-decoration:none;font-weight:bold;'>Track this return</a></div>";
        send(to, subject, wrapBranded(html));
    }

    public void sendPasswordResetLink(String to, String resetUrl) {
        String subject = "Reset Your Password - Cauvery Store";
        String body = "<h2 style='color:" + TEAL + ";margin-top:0;'>Reset Your Password</h2>"
                + "<p style='color:#4b5563;font-size:14px;'>Click the button below to choose a new password. This link is valid for 30 minutes and can only be used once.</p>"
                + "<div style='text-align:center;margin:20px 0;'>"
                + "<a href='" + resetUrl + "' style='background:" + TEAL + ";color:#fff;padding:12px 24px;border-radius:6px;text-decoration:none;font-weight:bold;'>Reset Password</a></div>"
                + "<p style='color:#9ca3af;font-size:12px;'>If you did not request this, please ignore this email. If the button doesn't work, copy and paste this link: " + resetUrl + "</p>";
        send(to, subject, wrapBranded(body));
    }

    public void sendWelcomeEmail(String to, String name) {
        String subject = "Welcome to Cauvery Store!";
        String body = "<h2 style='color:" + TEAL + ";margin-top:0;'>Welcome, " + escape(name) + "!</h2>"
                + "<p style='color:#4b5563;font-size:14px;'>Thank you for joining Cauvery Store. Start exploring our wide range of products!</p>"
                + "<div style='text-align:center;margin:20px 0;'>"
                + "<a href='https://cauverystore.in' style='background:" + TEAL + ";color:#fff;padding:12px 24px;border-radius:6px;text-decoration:none;font-weight:bold;'>Browse Products</a></div>";
        send(to, subject, wrapBranded(body));
    }

    public void sendPasswordResetConfirmation(String to) {
        String subject = "Your Password Has Been Changed - Cauvery Store";
        String changedAt = java.time.format.DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a")
                .format(java.time.LocalDateTime.now());
        String body = "<h2 style='color:" + TEAL + ";margin-top:0;'>Password Changed</h2>"
                + "<p style='color:#4b5563;font-size:14px;'>Your password was changed at <strong>" + changedAt + "</strong>. "
                + "If this wasn't you, please contact support immediately.</p>";
        send(to, subject, wrapBranded(body));
    }

    private static final DateTimeFormatter EMAIL_DATE_FORMAT = DateTimeFormatter.ofPattern("dd MMM yyyy");

    /** Full Amazon-style order confirmation: order summary, itemized products, shipping info, and charges breakdown. */
    public void sendOrderConfirmation(Order order, double discount) {
        if (order.getUser() == null || order.getUser().getEmail() == null) return;
        String to = order.getUser().getEmail();
        String customerName = escape(order.getUser().getFullName() != null ? order.getUser().getFullName() : "there");
        String orderId = String.valueOf(order.getId());
        String orderDate = order.getCreatedAt() != null ? order.getCreatedAt().format(EMAIL_DATE_FORMAT) : "-";

        String subject = "Your CauveryStore Order #" + orderId + " Has Been Confirmed";

        StringBuilder body = new StringBuilder();
        body.append("<h2 style='color:").append(TEAL).append(";margin-top:0;'>Order Confirmed!</h2>")
                .append("<p style='color:#4b5563;font-size:14px;'>Hello ").append(customerName)
                .append(", thank you for shopping with us.</p>");

        // Order summary
        body.append("<table role='presentation' width='100%' style='font-size:13px;color:#4b5563;margin:16px 0;'>")
                .append(summaryRow("Order ID", "#" + orderId))
                .append(summaryRow("Order Date", orderDate))
                .append(summaryRow("Payment Method", safe(order.getPaymentMethod())))
                .append(summaryRow("Billing & Shipping Address", formatAddress(order.getAddress())))
                .append("</table>");

        // Items purchased
        body.append("<h3 style='color:").append(TEAL).append(";font-size:15px;margin-bottom:8px;'>Items Purchased</h3>")
                .append("<table role='presentation' width='100%' style='border-collapse:collapse;font-size:13px;'>")
                .append("<tr style='background:").append(TEAL).append(";color:#ffffff;'>")
                .append("<th style='padding:8px;text-align:left;'>Product</th>")
                .append("<th style='padding:8px;text-align:center;'>Qty</th>")
                .append("<th style='padding:8px;text-align:right;'>Price</th>")
                .append("<th style='padding:8px;text-align:right;'>Subtotal</th></tr>");
        if (order.getItems() != null) {
            for (OrderItem item : order.getItems()) {
                String name = item.getProduct() != null ? item.getProduct().getName() : "Item";
                double lineSubtotal = item.getPrice() * item.getQuantity();
                body.append("<tr style='border-bottom:1px solid #e5e7eb;'>")
                        .append("<td style='padding:8px;'>").append(safe(name)).append("</td>")
                        .append("<td style='padding:8px;text-align:center;'>").append(item.getQuantity()).append("</td>")
                        .append("<td style='padding:8px;text-align:right;'>₹").append(String.format("%.2f", item.getPrice())).append("</td>")
                        .append("<td style='padding:8px;text-align:right;'>₹").append(String.format("%.2f", lineSubtotal)).append("</td>")
                        .append("</tr>");
            }
        }
        body.append("</table>");

        // Shipping information
        Address addr = order.getAddress();
        String estimatedDelivery = order.getCreatedAt() != null
                ? order.getCreatedAt().plusDays(5).format(EMAIL_DATE_FORMAT) + " - " + order.getCreatedAt().plusDays(7).format(EMAIL_DATE_FORMAT)
                : "5-7 business days";
        body.append("<h3 style='color:").append(TEAL).append(";font-size:15px;margin:20px 0 8px;'>Shipping Information</h3>")
                .append("<table role='presentation' width='100%' style='font-size:13px;color:#4b5563;'>")
                .append(summaryRow("Ship To", (addr != null ? safe(addr.getFullName()) + ", " + formatAddress(addr) + ", " + safe(addr.getPhone()) : "-")))
                .append(summaryRow("Estimated Delivery", estimatedDelivery))
                .append(summaryRow("Courier Partner", order.getCourier() != null ? safe(order.getCourier()) : "Will be assigned before shipping"))
                .append(summaryRow("Tracking ID", order.getTrackingNumber() != null ? safe(order.getTrackingNumber()) : "Tracking details will be shared once shipped"))
                .append("</table>");

        // Charges breakdown
        Double subTotal = order.getSubTotal();
        Double tax = order.getTax();
        Double deliveryCharge = order.getDeliveryCharge();
        body.append("<h3 style='color:").append(TEAL).append(";font-size:15px;margin:20px 0 8px;'>Charges Breakdown</h3>")
                .append("<table role='presentation' width='100%' style='font-size:13px;color:#4b5563;'>")
                .append(summaryRow("Subtotal", "₹" + String.format("%.2f", subTotal != null ? subTotal : 0)))
                .append(summaryRow("Shipping Charges", deliveryCharge != null && deliveryCharge > 0 ? "₹" + String.format("%.2f", deliveryCharge) : "FREE"))
;
        if (order.getGiftWrapCharge() != null && order.getGiftWrapCharge() > 0) {
            body.append(summaryRow("Gift Wrap", "₹" + String.format("%.2f", order.getGiftWrapCharge())));
        }
        // Prices include GST on current orders, so the tax is noted under the total rather
        // than listed as something added to it.
        if (!order.isTaxInclusive()) {
            body.append(summaryRow("Taxes/GST", "₹" + String.format("%.2f", tax != null ? tax : 0)));
        }
        if (discount > 0) {
            body.append(summaryRow("Discount", "-₹" + String.format("%.2f", discount)));
        }
        body.append("<tr style='border-top:2px solid ").append(TEAL).append(";font-weight:bold;color:").append(TEAL).append(";'>")
                .append("<td style='padding:8px 4px;'>Grand Total</td><td style='padding:8px 4px;text-align:right;'>₹")
                .append(String.format("%.2f", order.getTotalAmount())).append("</td></tr>");
        if (order.isTaxInclusive()) {
            body.append(summaryRow("Includes GST of", "₹" + String.format("%.2f", tax != null ? tax : 0)));
        }
        body.append("</table>");

        // Next steps
        body.append("<p style='color:#4b5563;font-size:13px;margin-top:20px;'>We'll notify you once your order has been shipped. "
                + "You can track your order anytime from your CauveryStore account.</p>");

        // Customer support
        body.append("<div style='background:").append(BEIGE).append(";padding:14px;border-radius:6px;margin-top:16px;font-size:12px;color:#4b5563;'>")
                .append("<strong>Need help?</strong><br/>")
                .append("Email: <a href='mailto:support@cauverystore.in'>support@cauverystore.in</a><br/>")
                .append("<a href='https://cauverystore.in/refund-policy'>Returns &amp; Refund Policy</a> &middot; "
                        + "<a href='https://cauverystore.in/help'>Help Center</a>")
                .append("</div>")
                .append("<p style='color:#9ca3af;font-size:12px;margin-top:16px;'>Thank you for choosing CauveryStore!</p>");

        send(to, subject, wrapBranded(body.toString()));
    }

    private static String summaryRow(String label, String value) {
        return "<tr><td style='padding:4px 8px 4px 0;color:#9ca3af;white-space:nowrap;vertical-align:top;'>" + label
                + "</td><td style='padding:4px 0;font-weight:600;'>" + value + "</td></tr>";
    }

    /**
     * The address as the customer entered it.
     *
     * Reads line1 and line2 in preference to street. New addresses are captured in the two-line
     * form and leave street empty, so a street-only formatter sent a confirmation whose address
     * began at the city - the house and road absent from the one document a customer checks
     * before their parcel goes out. Street is still read for rows predating the split.
     *
     * Country is omitted for India, being the default; anywhere else it is the line that matters
     * most.
     */
    private static String formatAddress(Address addr) {
        if (addr == null) return "-";
        java.util.List<String> parts = new java.util.ArrayList<>();
        if (addr.getLine1() != null && !addr.getLine1().isBlank()) parts.add(escape(addr.getLine1().trim()));
        else if (addr.getStreet() != null && !addr.getStreet().isBlank()) parts.add(escape(addr.getStreet().trim()));
        if (addr.getLine2() != null && !addr.getLine2().isBlank()) parts.add(escape(addr.getLine2().trim()));
        if (addr.getCity() != null && !addr.getCity().isBlank()) parts.add(escape(addr.getCity().trim()));
        parts.add(safe(addr.getState()) + " - " + safe(addr.getPincode()));
        if (addr.getCountry() != null && !addr.getCountry().isBlank()
                && !"India".equalsIgnoreCase(addr.getCountry().trim())) {
            parts.add(escape(addr.getCountry().trim()));
        }
        return String.join(", ", parts);
    }

    private static String safe(String s) {
        return s != null && !s.isBlank() ? escape(s) : "-";
    }

    public void sendOrderShipped(String to, Map<String, Object> orderData) {
        String subject = "Order Shipped - Cauvery Store";
        String orderId = escape(orderData.getOrDefault("orderId", "").toString());
        String body = "<h2 style='color:" + TEAL + ";margin-top:0;'>Your Order Has Been Shipped!</h2>"
                + "<p style='color:#4b5563;font-size:14px;'>Order <strong>#" + orderId + "</strong> is on its way.</p>";
        send(to, subject, wrapBranded(body));
    }

    public void sendOrderDelivered(String to, Map<String, Object> orderData) {
        String subject = "Order Delivered - Cauvery Store";
        String orderId = escape(orderData.getOrDefault("orderId", "").toString());
        String body = "<h2 style='color:" + TEAL + ";margin-top:0;'>Order Delivered!</h2>"
                + "<p style='color:#4b5563;font-size:14px;'>Order <strong>#" + orderId + "</strong> has been delivered. Enjoy your purchase!</p>";
        send(to, subject, wrapBranded(body));
    }

    public void sendPaymentReceived(String to, Map<String, Object> orderData) {
        String subject = "Payment Received - Cauvery Store";
        String orderId = escape(orderData.getOrDefault("orderId", "").toString());
        String body = "<h2 style='color:" + TEAL + ";margin-top:0;'>Payment Received</h2>"
                + "<p style='color:#4b5563;font-size:14px;'>We've received your payment for order <strong>#" + orderId + "</strong>.</p>"
                + "<p style='color:#4b5563;font-size:14px;'>Thank you for shopping with Cauvery Store.</p>";
        send(to, subject, wrapBranded(body));
    }

    /** Full cancellation email: order summary, cancelled items, refund status (if the order was paid), and reason. */
    public void sendCancellation(Order order, String reason, Refund refund) {
        if (order.getUser() == null || order.getUser().getEmail() == null) return;
        String to = order.getUser().getEmail();
        String customerName = escape(order.getUser().getFullName() != null ? order.getUser().getFullName() : "there");
        String orderId = String.valueOf(order.getId());
        String orderDate = order.getCreatedAt() != null ? order.getCreatedAt().format(EMAIL_DATE_FORMAT) : "-";
        boolean hadReason = reason != null && !reason.isBlank();

        String subject = "Your CauveryStore Order #" + orderId + " Has Been Cancelled";

        StringBuilder body = new StringBuilder();
        body.append("<h2 style='color:").append(RED).append(";margin-top:0;'>Order Cancelled</h2>")
                .append("<p style='color:#4b5563;font-size:14px;'>Hello ").append(customerName)
                .append(", we regret to inform you that your order has been cancelled.</p>");

        // Order summary
        body.append("<table role='presentation' width='100%' style='font-size:13px;color:#4b5563;margin:16px 0;'>")
                .append(summaryRow("Order ID", "#" + orderId))
                .append(summaryRow("Order Date", orderDate))
                .append(summaryRow("Payment Method", safe(order.getPaymentMethod())))
                .append("</table>");

        // Items cancelled
        body.append("<h3 style='color:").append(TEAL).append(";font-size:15px;margin-bottom:8px;'>Items Cancelled</h3>")
                .append("<table role='presentation' width='100%' style='border-collapse:collapse;font-size:13px;'>")
                .append("<tr style='background:").append(TEAL).append(";color:#ffffff;'>")
                .append("<th style='padding:8px;text-align:left;'>Product</th>")
                .append("<th style='padding:8px;text-align:center;'>Qty</th>")
                .append("<th style='padding:8px;text-align:right;'>Price</th>")
                .append("<th style='padding:8px;text-align:right;'>Subtotal</th></tr>");
        if (order.getItems() != null) {
            for (OrderItem item : order.getItems()) {
                String name = item.getProduct() != null ? item.getProduct().getName() : "Item";
                double lineSubtotal = item.getPrice() * item.getQuantity();
                body.append("<tr style='border-bottom:1px solid #e5e7eb;'>")
                        .append("<td style='padding:8px;'>").append(safe(name)).append("</td>")
                        .append("<td style='padding:8px;text-align:center;'>").append(item.getQuantity()).append("</td>")
                        .append("<td style='padding:8px;text-align:right;'>₹").append(String.format("%.2f", item.getPrice())).append("</td>")
                        .append("<td style='padding:8px;text-align:right;'>₹").append(String.format("%.2f", lineSubtotal)).append("</td>")
                        .append("</tr>");
            }
        }
        body.append("</table>");

        // Refund information - only relevant if the order was actually paid for
        String refundTimeline = "5-7 business days";
        if (refund != null) {
            body.append("<h3 style='color:").append(TEAL).append(";font-size:15px;margin:20px 0 8px;'>Refund Information</h3>")
                    .append("<table role='presentation' width='100%' style='font-size:13px;color:#4b5563;'>")
                    .append(summaryRow("Refund Amount", "₹" + String.format("%.2f", refund.getAmount() != null ? refund.getAmount() : 0)))
                    .append(summaryRow("Refund Method", "Original payment method"))
                    .append(summaryRow("Refund Status", refundStatusLabel(refund.getStatus())))
                    .append(summaryRow("Refund Timeline", refundTimeline))
                    .append("</table>");
        }

        // Cancellation reason
        body.append("<h3 style='color:").append(TEAL).append(";font-size:15px;margin:20px 0 8px;'>Cancellation Reason</h3>")
                .append("<p style='color:#4b5563;font-size:13px;'>").append(hadReason ? safe(reason) : "Order cancelled").append("</p>");

        // Next steps
        body.append("<p style='color:#4b5563;font-size:13px;margin-top:20px;'>")
                .append(refund != null ? "Refund will be processed within " + refundTimeline + ". " : "")
                .append("You can reorder anytime from your CauveryStore account.</p>");

        // Customer support
        body.append("<div style='background:").append(BEIGE).append(";padding:14px;border-radius:6px;margin-top:16px;font-size:12px;color:#4b5563;'>")
                .append("<strong>Need help?</strong><br/>")
                .append("Email: <a href='mailto:support@cauverystore.in'>support@cauverystore.in</a><br/>")
                .append("<a href='https://cauverystore.in/refund-policy'>Returns &amp; Refund Policy</a>")
                .append("</div>")
                .append("<p style='color:#9ca3af;font-size:12px;margin-top:16px;'>We hope to serve you again soon.</p>");

        send(to, subject, wrapBranded(body.toString()));
    }

    private static String refundStatusLabel(String status) {
        if (status == null) return "Processing";
        return switch (status) {
            case "COMPLETED" -> "Processed";
            case "PENDING" -> "Processing";
            case "FAILED" -> "Delayed - our team will process this manually";
            default -> status;
        };
    }

    public void sendRefundConfirmation(String to, Map<String, Object> refundData) {
        String subject = "Refund Processed - Cauvery Store";
        String amount = escape(refundData.getOrDefault("amount", "0").toString());
        String body = "<h2 style='color:" + TEAL + ";margin-top:0;'>Refund Processed</h2>"
                + "<p style='color:#4b5563;font-size:14px;'>A refund of <strong>\u20B9" + amount + "</strong> has been processed.</p>";
        send(to, subject, wrapBranded(body));
    }

    /**
     * Tells an admin that CBIC has published a GST rate notification the store has not applied.
     *
     * Says what to do next rather than only that something happened: the changes are already
     * drafted and waiting, and nothing is charged differently until somebody accepts them.
     */
    public void sendGstRateNotificationAlert(String to, String notificationNumber,
                                             java.time.LocalDate dated, java.time.LocalDate effectiveFrom,
                                             String description, int drafted) {
        String subject = "New GST rate notification " + notificationNumber + " - review needed";
        String body = "<h2 style='color:" + TEAL + ";margin-top:0;'>New GST rate notification</h2>"
                + "<p style='color:#4b5563;font-size:14px;'>CBIC has published <strong>" + escape(notificationNumber)
                + "</strong>" + (dated == null ? "" : ", dated " + dated) + ".</p>"
                + (effectiveFrom == null
                    ? "<p style='color:" + RED + ";font-size:14px;'>The date it comes into force could not be read. Open the notification to find it.</p>"
                    : "<p style='color:#4b5563;font-size:14px;'>It comes into force on <strong>" + effectiveFrom + "</strong>.</p>")
                + (description == null || description.isBlank() ? ""
                    : "<p style='color:#4b5563;font-size:14px;'>" + escape(description) + "</p>")
                + "<p style='color:#4b5563;font-size:14px;'>" + (drafted > 0
                    ? drafted + " change(s) have been drafted from it and are waiting for your decision."
                    : "No changes could be drafted from it automatically, so it needs reading by hand.")
                + " <strong>No rate has been changed.</strong> Nothing is charged differently until the "
                + "changes are accepted.</p>"
                + "<div style='text-align:center;margin:20px 0;'>"
                + "<a href='https://cauverystore.in/admin/gst-rates' style='background:" + TEAL
                + ";color:#fff;padding:12px 24px;border-radius:6px;text-decoration:none;font-weight:bold;'>Review the changes</a></div>";
        send(to, subject, wrapBranded(body));
    }

    /** Something to do on the Supplier Orders page. Carries no customer details. */
    public void sendSupplierOrderAlert(String to, String title, String message) {
        String body = "<h2 style='color:" + TEAL + ";margin-top:0;'>" + escape(title) + "</h2>"
                + "<p style='color:#4b5563;font-size:14px;'>" + escape(message) + "</p>"
                + "<div style='text-align:center;margin:20px 0;'>"
                + "<a href='https://cauverystore.in/admin/supplier-orders' style='background:" + TEAL
                + ";color:#fff;padding:12px 24px;border-radius:6px;text-decoration:none;font-weight:bold;'>Open Supplier Orders</a></div>";
        send(to, title, wrapBranded(body));
    }

    /** Something the store owner should know or do. Carries no customer details. */
    public void sendOwnerAlert(String to, String title, String message, String adminPath, String button) {
        String body = "<h2 style='color:" + TEAL + ";margin-top:0;'>" + escape(title) + "</h2>"
                + "<p style='color:#4b5563;font-size:14px;'>" + escape(message) + "</p>"
                + "<div style='text-align:center;margin:20px 0;'>"
                + "<a href='https://cauverystore.in" + adminPath + "' style='background:" + TEAL
                + ";color:#fff;padding:12px 24px;border-radius:6px;text-decoration:none;font-weight:bold;'>" + escape(button) + "</a></div>";
        send(to, title, wrapBranded(body));
    }

    /** A product the stock and price watcher hid because it needs a person's decision. */
    public void sendWatcherAlert(String to, String title, String message) {
        String body = "<h2 style='color:" + TEAL + ";margin-top:0;'>" + escape(title) + "</h2>"
                + "<p style='color:#4b5563;font-size:14px;'>" + escape(message) + "</p>"
                + "<p style='color:#4b5563;font-size:14px;'>Check the product, then switch it back on when it is right.</p>"
                + "<div style='text-align:center;margin:20px 0;'>"
                + "<a href='https://cauverystore.in/admin/products' style='background:" + TEAL
                + ";color:#fff;padding:12px 24px;border-radius:6px;text-decoration:none;font-weight:bold;'>Open products</a></div>";
        send(to, title, wrapBranded(body));
    }

    /** One email per check listing the GST rule notifications and circulars found that day. */
    public void sendGstRuleUpdatesDigest(String to, java.util.List<com.cauverystore.entities.GstRuleUpdate> found) {
        if (found == null || found.isEmpty()) return;
        String subject = found.size() == 1
                ? "New GST rule change " + found.get(0).getNumber() + " - please read"
                : found.size() + " new GST rule changes - please read";
        StringBuilder rows = new StringBuilder();
        for (com.cauverystore.entities.GstRuleUpdate u : found) {
            rows.append("<li style='margin-bottom:6px;'><strong>").append(escape(u.getNumber())).append("</strong>")
                .append(u.getIssuedOn() == null ? "" : " (" + u.getIssuedOn() + ")")
                .append(" - ").append(escape(u.getTitle())).append("</li>");
        }
        String body = "<h2 style='color:" + TEAL + ";margin-top:0;'>New GST rule changes</h2>"
                + "<p style='color:#4b5563;font-size:14px;'>CBIC or GSTN has published the following. They change "
                + "rules (returns, invoicing, registration, e-commerce duties), not product rates, so "
                + "nothing in the store has changed. Someone needs to read each one and record whether "
                + "the store has to act.</p>"
                + "<ul style='color:#374151;font-size:14px;padding-left:18px;'>" + rows + "</ul>"
                + "<div style='text-align:center;margin:20px 0;'>"
                + "<a href='https://cauverystore.in/admin/gst-compliance' style='background:" + TEAL
                + ";color:#fff;padding:12px 24px;border-radius:6px;text-decoration:none;font-weight:bold;'>Review them</a></div>";
        send(to, subject, wrapBranded(body));
    }

    /** Where Contact Us messages are delivered. */
    @Value("${support.inbox.email:support@cauverystore.in}")
    private String supportInbox;

    public void sendContactMessage(com.cauverystore.entities.ContactMessage m) {
        String subject = "Contact Us: " + (m.getSubject() != null ? m.getSubject() : "New message") + " - " + m.getName();
        String body = "<h2 style='color:" + TEAL + ";margin-top:0;'>New Contact Us message</h2>"
                + "<p style='color:#4b5563;font-size:14px;'><strong>From:</strong> " + escape(m.getName())
                + " &lt;" + escape(m.getEmail()) + "&gt;<br/>"
                + "<strong>Subject:</strong> " + escape(m.getSubject() != null ? m.getSubject() : "-") + "<br/>"
                + "<strong>Message no.:</strong> " + m.getId() + "</p>"
                + "<div style='background:" + BEIGE + ";padding:16px;border-radius:6px;white-space:pre-wrap;color:#111827;font-size:14px;'>"
                + escape(m.getMessage()) + "</div>"
                + "<p style='color:#9ca3af;font-size:12px;'>Reply to this email to answer the customer directly.</p>";
        if (!configured) {
            log.warn("Email not configured. Contact message {} saved but not emailed.", m.getId());
            return;
        }
        String replyTo = m.getEmail();
        String html = wrapBranded(body);
        sender.execute(() -> deliver(supportInbox, subject, html, replyTo));
    }

    /** Tells support that someone used the Feedback tab. The photo stays in Admin -> Feedback. */
    public void sendFeedbackNotice(com.cauverystore.entities.CustomerFeedback f) {
        String kind = switch (f.getType()) {
            case "COMPLAINT" -> "Complaint";
            case "SUGGESTION" -> "Suggestion";
            default -> "Feedback";
        };
        String who = f.getName() != null ? f.getName() : "A visitor";
        String subject = kind + " from the website - " + who;
        String body = "<h2 style='color:" + TEAL + ";margin-top:0;'>New " + kind.toLowerCase() + " from the Feedback tab</h2>"
                + "<p style='color:#4b5563;font-size:14px;'><strong>From:</strong> " + escape(who)
                + (f.getEmail() != null ? " &lt;" + escape(f.getEmail()) + "&gt;" : " (no email given)") + "<br/>"
                + "<strong>Page:</strong> " + escape(f.getPageUrl() != null ? f.getPageUrl() : "-") + "<br/>"
                + "<strong>Photo attached:</strong> " + (f.isHasPhoto() ? "Yes, see Admin &rarr; Feedback" : "No") + "<br/>"
                + "<strong>Feedback no.:</strong> " + f.getId() + "</p>"
                + "<div style='background:" + BEIGE + ";padding:16px;border-radius:6px;white-space:pre-wrap;color:#111827;font-size:14px;'>"
                + escape(f.getMessage()) + "</div>"
                + (f.getEmail() != null ? "<p style='color:#9ca3af;font-size:12px;'>Reply to this email to answer the customer directly.</p>" : "");
        if (!configured) {
            log.warn("Email not configured. Feedback {} saved but not emailed.", f.getId());
            return;
        }
        String html = wrapBranded(body);
        if (f.getEmail() != null) {
            String replyTo = f.getEmail();
            sender.execute(() -> deliver(supportInbox, subject, html, replyTo));
        } else {
            sender.execute(() -> deliver(supportInbox, subject, html));
        }
    }

    /**
     * Passes on an email the store received at its own address (see InboundEmailService).
     *
     * Sent synchronously so the caller can record whether it went. Reply-To is the original
     * sender, so pressing Reply in the personal inbox answers the customer directly.
     * Attachments are handed to Resend as short-lived download links that it fetches while
     * sending.
     */
    public boolean forwardReceived(java.util.List<String> to, String replyToAddress, String subject, String html,
                                   java.util.List<com.resend.services.emails.model.Attachment> attachments) {
        if (!configured || to == null || to.isEmpty()) return false;
        try {
            CreateEmailOptions.Builder b = CreateEmailOptions.builder()
                    .from(fromEmail)
                    .to(to)
                    .subject(subject)
                    .html(html);
            if (replyToAddress != null && !replyToAddress.isBlank()) b.replyTo(replyToAddress);
            if (attachments != null && !attachments.isEmpty()) b.attachments(attachments);
            resend.emails().send(b.build());
            return true;
        } catch (Exception e) {
            log.error("Failed to forward received email to {}: {}", to, e.getMessage(), e);
            return false;
        }
    }

    /** An automatic answer to a customer. Sent now so the caller can record whether it went. */
    public boolean sendSupportReply(String to, String subject, String text) {
        if (!configured || to == null || to.isBlank()) return false;
        try {
            String body = "<div style='color:#374151;font-size:14px;line-height:1.6;'>"
                    + escape(text).replace("\n", "<br/>") + "</div>";
            CreateEmailOptions.Builder b = CreateEmailOptions.builder()
                    .from(fromEmail)
                    .to(to)
                    .subject(subject)
                    .html(wrapBranded(body));
            if (defaultReplyTo != null && !defaultReplyTo.isBlank()) b.replyTo(defaultReplyTo.trim());
            resend.emails().send(b.build());
            return true;
        } catch (Exception e) {
            log.error("Failed to send an automatic support reply: {}", e.getMessage());
            return false;
        }
    }

    public boolean isConfigured() {
        return configured;
    }

    static String escape(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void send(String to, String subject, String html) {
        if (!configured) {
            log.warn("Email not configured. Would have sent to {} with subject: {}", to, subject);
            return;
        }
        sender.execute(() -> deliver(to, subject, html));
    }

    private void deliver(String to, String subject, String html) {
        deliver(to, subject, html, defaultReplyTo == null || defaultReplyTo.isBlank() ? null : defaultReplyTo.trim());
    }

    private void deliver(String to, String subject, String html, String replyTo) {
        try {
            CreateEmailOptions.Builder builder = CreateEmailOptions.builder()
                    .from(fromEmail)
                    .to(to)
                    .subject(subject)
                    .html(html);
            if (replyTo != null) builder.replyTo(replyTo);
            CreateEmailOptions request = builder.build();
            resend.emails().send(request);
            log.info("Email sent to {} with subject: {}", to, subject);
        } catch (Exception e) {
            log.error("Failed to send email to {} (subject: {}): {}", to, subject, e.getMessage(), e);
        }
    }
}
