package com.mangateca.api.inventory.web;

import java.time.Instant;
import java.util.UUID;

/** Stock de un producto. */
public record StockResponse(UUID productId, int quantity, boolean lowStock, long version, Instant updatedAt) {
}
