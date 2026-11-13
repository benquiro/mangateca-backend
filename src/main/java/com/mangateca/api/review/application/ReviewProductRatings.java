package com.mangateca.api.review.application;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.mangateca.api.catalog.ProductRating;
import com.mangateca.api.catalog.ProductRatings;

/**
 * Resumen de calificaciones con caché por producto (R4). <strong>No</strong> es transaccional a propósito: un acierto
 * no debe tomar una conexión ni abrir una transacción (R2). Los productos que faltan en la caché se piden en una sola
 * llamada a {@link RatingCounts}, que sí es {@code readOnly}.
 *
 * <p>
 * Contrato del puerto: un producto sin reseñas visibles no aparece en el mapa. Internamente se guarda como resumen
 * vacío para no volver a consultarlo.
 */
@Service
public class ReviewProductRatings implements ProductRatings {

	private final RatingCache cache;

	private final RatingCounts counts;

	public ReviewProductRatings(RatingCache cache, RatingCounts counts) {
		this.cache = cache;
		this.counts = counts;
	}

	@Override
	public Map<UUID, ProductRating> findByProductIds(Collection<UUID> productIds) {
		if (productIds.isEmpty()) {
			return Map.of();
		}
		long generation = this.cache.generation();
		Map<UUID, ProductRating> found = new HashMap<>();
		List<UUID> missing = new ArrayList<>();
		for (UUID productId : new LinkedHashSet<>(productIds)) {
			ProductRating cached = this.cache.find(generation, productId);
			if (cached != null) {
				found.put(productId, cached);
			}
			else {
				missing.add(productId);
			}
		}
		if (!missing.isEmpty()) {
			Map<UUID, ProductRating> loaded = this.counts.countVisible(missing);
			for (UUID productId : missing) {
				ProductRating rating = loaded.getOrDefault(productId, ProductRating.empty());
				this.cache.put(generation, productId, rating);
				found.put(productId, rating);
			}
		}
		found.values().removeIf(rating -> rating.count() == 0);
		return Map.copyOf(found);
	}

}
