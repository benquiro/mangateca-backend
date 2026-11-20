package com.mangateca.api.review.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import com.mangateca.api.review.domain.ReviewStatus;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Reseña vista por su autor. {@code coverUrl}, {@code title}, {@code comment}, {@code editedAt} y {@code hiddenReason}
 * se omiten si no existen.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MyReviewResponse(UUID id, UUID productId, String productTitle,
		@Schema(description = "Portada actual del producto reseñado; ausente si el producto ya no existe.") @Nullable String coverUrl,
		int rating, @Nullable String title, @Nullable String comment, Instant createdAt, @Nullable Instant editedAt,
		ReviewStatus status, @Nullable String hiddenReason) {

}
