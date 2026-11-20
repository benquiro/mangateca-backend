package com.mangateca.api.review.application;

import com.mangateca.api.catalog.ProductSaleInfo;
import com.mangateca.api.review.domain.Review;
import com.mangateca.api.review.domain.ReviewStatus;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Vista de una reseña para su autor, con el título y la portada actual del producto reseñado (FR-010). La portada falta
 * si el producto ya no existe.
 */
public record MyReview(UUID id, UUID productId, String productTitle, @Nullable String coverUrl, int rating,
		@Nullable String title, @Nullable String comment, Instant createdAt, @Nullable Instant editedAt,
		ReviewStatus status, @Nullable String hiddenReason) {

	public static MyReview of(Review review, @Nullable ProductSaleInfo product) {
		return new MyReview(review.getId(), review.getProductId(), product == null ? "" : product.title(),
				product == null ? null : product.coverUrl(), review.getRating(), review.getTitle(),
				review.getComment(), review.getCreatedAt(), review.getEditedAt(), review.getStatus(),
				review.getHiddenReason());
	}

}
