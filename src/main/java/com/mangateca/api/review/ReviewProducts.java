package com.mangateca.api.review;

import com.mangateca.api.review.domain.ReviewRepository;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * API pública del módulo {@code review}, consumida por {@code audit}: el producto al que pertenece cada reseña, por
 * lote y en cualquier estado de la reseña. No expone la entidad ni el contenido de la reseña.
 */
@Service
@Transactional(readOnly = true)
public class ReviewProducts {

	private final ReviewRepository reviews;

	public ReviewProducts(ReviewRepository reviews) {
		this.reviews = reviews;
	}

	/** Producto por ID de las reseñas existentes entre {@code reviewIds}; una colección vacía no consulta. */
	public Map<UUID, UUID> findProductIdsByReviewIds(Collection<UUID> reviewIds) {
		if (reviewIds.isEmpty()) {
			return Map.of();
		}
		Map<UUID, UUID> products = new HashMap<>();
		for (Object[] row : this.reviews.findProductIdsByIdIn(reviewIds)) {
			products.put((UUID) row[0], (UUID) row[1]);
		}
		return Map.copyOf(products);
	}

}
