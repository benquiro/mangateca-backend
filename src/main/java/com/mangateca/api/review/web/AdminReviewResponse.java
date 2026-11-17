package com.mangateca.api.review.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.mangateca.api.review.domain.ReviewStatus;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Reseña vista por el administrador. Los datos opcionales se omiten si no existen. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AdminReviewResponse(UUID id, UUID productId, String productTitle, UUID authorId,
		String authorDisplayName, int rating, @Nullable String title, @Nullable String comment, Instant createdAt,
		@Nullable Instant editedAt, ReviewStatus status, @Nullable String hiddenReason, @Nullable UUID hiddenBy,
		@Nullable Instant hiddenAt) {

}
