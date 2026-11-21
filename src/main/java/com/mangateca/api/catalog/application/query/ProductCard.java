package com.mangateca.api.catalog.application.query;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import com.mangateca.api.catalog.domain.OfferWindow;
import com.mangateca.api.catalog.domain.ProductType;

/**
 * Vista inmutable de un producto en un listado, con los campos de {@code ProductSummaryResponse} salvo el resumen
 * de calificaciones, que cambia con las reseñas y se combina después. {@code price} es el precio normal; las
 * {@code offers} (no vencidas) permiten resolver el precio efectivo con el reloj al servir la respuesta.
 */
public record ProductCard(UUID id, String title, ProductType type, List<NamedView> authors, long price,
		String coverUrl, @Nullable NamedView series, @Nullable Integer volumeNumber, List<OfferWindow> offers,
		LocalDate publicationDate, @Nullable Instant addedAt) {

	public ProductCard {
		authors = List.copyOf(authors);
		offers = offers == null ? List.of() : List.copyOf(offers);
	}


}
