package com.mangateca.api.review.application;

import com.mangateca.api.review.domain.Review;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Vista pública de una reseña visible: nunca incluye el ID ni el correo del autor (FR-013, SC-006). */
public record PublicReview(UUID id, int rating, @Nullable String title, @Nullable String comment,
		String authorDisplayName, Instant createdAt, @Nullable Instant editedAt, boolean verifiedPurchase) {

	/** Toda reseña nace de una compra entregada, por lo que siempre es verificada (FR-002). */
	public static PublicReview of(Review review, String authorDisplayName) {
		return new PublicReview(review.getId(), review.getRating(), review.getTitle(), review.getComment(),
				authorDisplayName, review.getCreatedAt(), review.getEditedAt(), true);
	}

}
