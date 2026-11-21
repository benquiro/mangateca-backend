package com.mangateca.api.catalog.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import com.mangateca.api.catalog.domain.ProductType;

/** Detalle completo de un producto publicado. */
public record ProductDetailResponse(UUID id, String title, ProductType type, String synopsis,
		List<AuthorCreditResponse> authors, NamedResponse publisher, List<NamedResponse> genres, @Schema(nullable = true) @Nullable String isbn,
		String language, int pageCount, LocalDate publicationDate, long price, String coverUrl,
		@Schema(nullable = true) @Nullable SeriesReferenceResponse series, @Schema(nullable = true) @Nullable Integer volumeNumber, RatingSummaryResponse rating, @Schema(nullable = true) @Nullable OfferResponse offer,
		List<ProductImageResponse> images, boolean available,
		@Schema(description = "Verdadero si quedan pocas unidades (hay stock, pero no más que el umbral de stock bajo).") boolean lowStock,
		@Schema(nullable = true, description = "Unidades disponibles; solo se informa con stock bajo, nulo en otro caso.") @Nullable Integer stockQuantity) {
}
