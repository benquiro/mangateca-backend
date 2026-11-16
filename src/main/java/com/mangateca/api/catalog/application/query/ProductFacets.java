package com.mangateca.api.catalog.application.query;

import java.util.List;

/**
 * Recuentos de productos publicados. {@code total} usa todos los filtros; cada grupo, todos menos el suyo y acotado
 * a {@link ProductFacetService#MAX_OPTIONS} opciones. Vista inmutable apta para la caché.
 */
public record ProductFacets(long total, List<FacetCount> genres, List<FacetCount> authors,
		List<FacetCount> publishers, List<FacetCount> series) {

	public ProductFacets {
		genres = List.copyOf(genres);
		authors = List.copyOf(authors);
		publishers = List.copyOf(publishers);
		series = List.copyOf(series);
	}

}
