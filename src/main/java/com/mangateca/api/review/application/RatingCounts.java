package com.mangateca.api.review.application;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.mangateca.api.catalog.ProductRating;
import com.mangateca.api.review.domain.RatingCountRow;
import com.mangateca.api.review.domain.ReviewRepository;

/**
 * Consulta agregada de calificaciones por lote (research R2, R13): una sola consulta para todos los productos. Es
 * la parte transaccional que {@link ReviewProductRatings} invoca solo cuando la caché no tiene el resumen (R4).
 */
@Component
@Transactional(readOnly = true)
public class RatingCounts {

	private final ReviewRepository reviewRepository;

	public RatingCounts(ReviewRepository reviewRepository) {
		this.reviewRepository = reviewRepository;
	}

	/** Resumen de cada producto con reseñas visibles; los que no tienen ninguna no aparecen en el mapa. */
	public Map<UUID, ProductRating> countVisible(Collection<UUID> productIds) {
		if (productIds.isEmpty()) {
			return Map.of();
		}
		Map<UUID, Map<Integer, Long>> countsByProduct = new HashMap<>();
		for (RatingCountRow row : this.reviewRepository.countVisibleByProductIdIn(productIds)) {
			countsByProduct.computeIfAbsent(row.productId(), id -> new HashMap<>()).put(row.rating(), row.count());
		}
		Map<UUID, ProductRating> ratings = new HashMap<>();
		countsByProduct.forEach((productId, counts) -> ratings.put(productId, ProductRating.of(counts)));
		return Map.copyOf(ratings);
	}

}
