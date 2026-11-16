package com.mangateca.api.review.application;

import com.mangateca.api.review.domain.Review;
import com.mangateca.api.review.domain.ReviewStatus;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Vista de una reseña para su autor, con el título del producto reseñado (FR-010). */
public record MyReview(UUID id, UUID productId, String productTitle, int rating, @Nullable String title,
		@Nullable String comment, Instant createdAt, @Nullable Instant editedAt, ReviewStatus status,
		@Nullable String hiddenReason) {

	public static MyReview of(Review review, String productTitle) {
		return new MyReview(review.getId(), review.getProductId(), productTitle, review.getRating(),
				review.getTitle(), review.getComment(), review.getCreatedAt(), review.getEditedAt(),
				review.getStatus(), review.getHiddenReason());
	}

}
