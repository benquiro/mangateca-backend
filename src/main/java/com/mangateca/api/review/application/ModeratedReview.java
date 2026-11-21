package com.mangateca.api.review.application;

import com.mangateca.api.review.domain.Review;
import com.mangateca.api.review.domain.ReviewStatus;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Vista de moderación de una reseña: autor identificado y datos de ocultación vigentes (FR-018). */
public record ModeratedReview(UUID id, UUID productId, String productTitle, UUID authorId, String authorDisplayName,
		int rating, @Nullable String title, @Nullable String comment, Instant createdAt, @Nullable Instant editedAt,
		ReviewStatus status, @Nullable String hiddenReason, @Nullable UUID hiddenBy, @Nullable Instant hiddenAt,
		@Nullable String hiddenByEmail, @Nullable String coverUrl) {

	public static ModeratedReview of(Review review, String productTitle, String authorDisplayName,
			@Nullable String hiddenByEmail, @Nullable String coverUrl) {
		return new ModeratedReview(review.getId(), review.getProductId(), productTitle, review.getAuthorId(),
				authorDisplayName, review.getRating(), review.getTitle(), review.getComment(), review.getCreatedAt(),
				review.getEditedAt(), review.getStatus(), review.getHiddenReason(), review.getHiddenBy(),
				review.getHiddenAt(), hiddenByEmail, coverUrl);
	}

}
