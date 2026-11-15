package com.mangateca.api.catalog.application.query;

import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import com.mangateca.api.catalog.domain.ProductType;

/**
 * Vista inmutable de un producto en un listado, con los campos de {@code ProductSummaryResponse} salvo el resumen
 * de calificaciones, que cambia con las reseñas y se combina después.
 */
public record ProductCard(UUID id, String title, ProductType type, List<NamedView> authors, long price,
		String coverUrl, @Nullable NamedView series, @Nullable Integer volumeNumber) {

	public ProductCard {
		authors = List.copyOf(authors);
	}

}
