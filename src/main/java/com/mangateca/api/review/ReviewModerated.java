package com.mangateca.api.review;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Domain event published inside the moderation transaction when an administrator hides or restores
 * a review.
 */
public record ReviewModerated(
    UUID reviewId,
    String previousStatus,
    String newStatus,
    @Nullable String reason,
    UUID moderatedBy,
    String moderatedByEmail,
    Instant occurredAt) {

  public ReviewModerated {
    Objects.requireNonNull(reviewId, "reviewId");
    Objects.requireNonNull(previousStatus, "previousStatus");
    Objects.requireNonNull(newStatus, "newStatus");
    Objects.requireNonNull(moderatedBy, "moderatedBy");
    Objects.requireNonNull(moderatedByEmail, "moderatedByEmail");
    Objects.requireNonNull(occurredAt, "occurredAt");
    if (previousStatus.isBlank() || newStatus.isBlank()) {
      throw new IllegalArgumentException("statuses must not be blank");
    }
    if (previousStatus.equals(newStatus)) {
      throw new IllegalArgumentException("previous and new status must differ");
    }
    if (reason != null && reason.isBlank()) {
      throw new IllegalArgumentException("reason must not be blank when present");
    }
    if (moderatedByEmail.isBlank()) {
      throw new IllegalArgumentException("moderatedByEmail must not be blank");
    }
  }
}
