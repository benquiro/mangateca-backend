package com.mangateca.api.catalog.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import com.mangateca.api.catalog.domain.ProductType;

/** Tarjeta de producto del listado. {@code price} es el precio efectivo; {@code offer} es nula sin oferta vigente. */
public record ProductSummaryResponse(UUID id, String title, ProductType type, List<NamedResponse> authors, long price,
		String coverUrl, @Schema(nullable = true) @Nullable NamedResponse series, @Schema(nullable = true) @Nullable Integer volumeNumber, RatingOverviewResponse rating, boolean available,
		@Schema(nullable = true) @Nullable OfferResponse offer) {
}
