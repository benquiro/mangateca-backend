package com.mangateca.api.catalog.web;

import java.util.List;

/** Recuentos del catálogo; {@code total} coincide con {@code page.totalElements} del listado con los mismos filtros. */
public record ProductFacetsResponse(long total, List<FacetCountResponse> genres, List<FacetCountResponse> authors,
		List<FacetCountResponse> publishers, List<FacetCountResponse> series) {
}
