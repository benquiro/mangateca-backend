package com.mangateca.api.catalog;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Domain event published inside the administrative transaction when a product's publication status
 * changes or a draft product is deleted.
 */
public record ProductStatusChanged(
    UUID productId,
    String previousStatus,
    String newStatus,
    UUID changedBy,
    String changedByEmail,
    Instant occurredAt) {

  public ProductStatusChanged {
    Objects.requireNonNull(productId, "productId");
    Objects.requireNonNull(previousStatus, "previousStatus");
    Objects.requireNonNull(newStatus, "newStatus");
    Objects.requireNonNull(changedBy, "changedBy");
    Objects.requireNonNull(changedByEmail, "changedByEmail");
    Objects.requireNonNull(occurredAt, "occurredAt");
    if (previousStatus.isBlank() || newStatus.isBlank()) {
      throw new IllegalArgumentException("statuses must not be blank");
    }
    if (previousStatus.equals(newStatus)) {
      throw new IllegalArgumentException("previous and new status must differ");
    }
    if (changedByEmail.isBlank()) {
      throw new IllegalArgumentException("changedByEmail must not be blank");
    }
  }
}
