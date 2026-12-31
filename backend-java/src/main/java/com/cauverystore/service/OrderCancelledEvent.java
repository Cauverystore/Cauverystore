package com.cauverystore.service;

/** A cancelled order that had been booked with Shiprocket. Acted on only once the cancellation is saved. */
public record OrderCancelledEvent(Long orderId, Long shiprocketOrderId, String trackingNumber) {}
