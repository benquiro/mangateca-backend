package com.mangateca.api.catalog;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Puerto de lectura del resumen de calificaciones de productos. Lo implementa el módulo {@code review}; {@code catalog}
 * lo consume sin depender de él (research R2).
 */
public interface ProductRatings {

	/**
	 * Resumen por producto, solo con reseñas visibles. Un producto sin reseñas visibles no aparece en el mapa.
	 */
	Map<UUID, ProductRating> findByProductIds(Collection<UUID> productIds);

}
