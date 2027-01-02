package com.cauverystore.service;

/** An order took stock. size is null for a product without sizes; left is what remains of that size (or product). */
public record StockSoldEvent(Long productId, String productName, String size, int left) {}
