package com.mangateca.api.review.application;

import com.mangateca.api.catalog.ProductMetrics;
import com.mangateca.api.review.domain.RatingTotals;
import com.mangateca.api.review.domain.ReviewRepository;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Recalcula el agregado de valoraciones visibles de un producto y lo escribe en la proyección del catálogo, dentro de la
 * transacción de quien llama (research R1). Un único punto para crear, editar, borrar, ocultar y mostrar.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class ProductMetricsRatingSync {

	private final ReviewRepository reviewRepository;

	private final ProductMetrics productMetrics;

	ProductMetricsRatingSync(ReviewRepository reviewRepository, ProductMetrics productMetrics) {
		this.reviewRepository = reviewRepository;
		this.productMetrics = productMetrics;
	}

	void refresh(UUID productId) {
		reviewRepository.lockProductAggregate(productId);
		RatingTotals totals = reviewRepository.totalsVisible(productId);
		productMetrics.updateRating(productId, Math.toIntExact(totals.count()), Math.toIntExact(totals.sum()));
	}

}
