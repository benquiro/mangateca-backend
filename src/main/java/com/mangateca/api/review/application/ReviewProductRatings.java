package com.mangateca.api.review.application;

import com.mangateca.api.catalog.ProductRating;
import com.mangateca.api.catalog.ProductRatings;
import com.mangateca.api.review.domain.RatingCountRow;
import com.mangateca.api.review.domain.ReviewRepository;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Resumen de calificaciones calculado en lectura con una sola consulta agregada por lote (research R2). */
@Service
@Transactional(readOnly = true)
public class ReviewProductRatings implements ProductRatings {

	private final ReviewRepository reviewRepository;

	public ReviewProductRatings(ReviewRepository reviewRepository) {
		this.reviewRepository = reviewRepository;
	}

	@Override
	public Map<UUID, ProductRating> findByProductIds(Collection<UUID> productIds) {
		if (productIds.isEmpty()) {
			return Map.of();
		}
		Map<UUID, Map<Integer, Long>> countsByProduct = new HashMap<>();
		for (RatingCountRow row : reviewRepository.countVisibleByProductIdIn(productIds)) {
			countsByProduct.computeIfAbsent(row.productId(), id -> new HashMap<>()).put(row.rating(), row.count());
		}
		Map<UUID, ProductRating> ratings = new HashMap<>();
		countsByProduct.forEach((productId, counts) -> ratings.put(productId, ProductRating.of(counts)));
		return Map.copyOf(ratings);
	}

}
