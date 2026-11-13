package com.mangateca.api.catalog;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Resumen de calificaciones de un producto: reseñas visibles, promedio con un decimal (mitad hacia arriba, ausente sin
 * reseñas) y distribución con las claves 1..5 (data-model, research R3).
 */
public record ProductRating(long count, @Nullable BigDecimal average, Map<Integer, Long> distribution) {

	private static final Set<Integer> STARS = Set.of(1, 2, 3, 4, 5);

	public ProductRating {
		if (!STARS.equals(distribution.keySet())) {
			throw new IllegalArgumentException("la distribución debe tener exactamente las claves 1 a 5");
		}
		long total = 0;
		for (long value : distribution.values()) {
			if (value < 0) {
				throw new IllegalArgumentException("la distribución no admite conteos negativos");
			}
			total += value;
		}
		if (count != total) {
			throw new IllegalArgumentException("count debe ser la suma de la distribución");
		}
		distribution = Map.copyOf(distribution);
	}

	/** Resumen a partir de los conteos por estrellas; una clave ausente cuenta 0 y una fuera de 1..5 se rechaza. */
	public static ProductRating of(Map<Integer, Long> countsByStars) {
		Map<Integer, Long> distribution = new HashMap<>();
		for (int stars : STARS) {
			distribution.put(stars, 0L);
		}
		for (Map.Entry<Integer, Long> entry : countsByStars.entrySet()) {
			if (!STARS.contains(entry.getKey())) {
				throw new IllegalArgumentException("las estrellas deben estar entre 1 y 5");
			}
			distribution.put(entry.getKey(), entry.getValue());
		}
		long count = 0;
		long weighted = 0;
		for (Map.Entry<Integer, Long> entry : distribution.entrySet()) {
			count += entry.getValue();
			weighted += entry.getKey() * entry.getValue();
		}
		BigDecimal average = count == 0 ? null
				: BigDecimal.valueOf(weighted).divide(BigDecimal.valueOf(count), 1, RoundingMode.HALF_UP);
		return new ProductRating(count, average, distribution);
	}

	/** Producto sin reseñas visibles. */
	public static ProductRating empty() {
		return of(Map.of());
	}

}
