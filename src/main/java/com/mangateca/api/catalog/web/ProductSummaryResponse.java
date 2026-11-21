package com.mangateca.api.catalog.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import com.mangateca.api.catalog.domain.ProductType;

/** Tarjeta de producto del listado. {@code price} es el precio efectivo; {@code offer} es nula sin oferta vigente. */
public record ProductSummaryResponse(UUID id, String title, ProductType type, List<NamedResponse> authors, long price,
		String coverUrl, @Schema(nullable = true) @Nullable NamedResponse series, @Schema(nullable = true) @Nullable Integer volumeNumber, RatingOverviewResponse rating, boolean available,
		@Schema(description = "Verdadero si quedan pocas unidades (hay stock, pero no más que el umbral de stock bajo).") boolean lowStock,
		@Schema(nullable = true, description = "Unidades disponibles; solo se informa con stock bajo, nulo en otro caso.") @Nullable Integer stockQuantity,
		@Schema(nullable = true) @Nullable OfferResponse offer,
		@Schema(description = "Fecha de publicación (lanzamiento) del tomo; puede ser futura.") LocalDate publicationDate,
		@Schema(nullable = true, description = "Instante en que el producto se publicó por primera vez en la tienda (fecha de alta).") @Nullable Instant addedAt) {
}
