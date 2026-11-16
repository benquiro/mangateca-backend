package com.mangateca.api.catalog.web;

import org.jspecify.annotations.Nullable;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Colección editorial publicada, sin sus productos")
public record CollectionSummaryResponse(
		@Schema(description = "Identificador legible, único", example = "coleccionismo") String slug, String title,
		@Schema(nullable = true) @Nullable String description,
		@Schema(description = "Imagen https", nullable = true) @Nullable String imageUrl,
		@Schema(description = "Posición de visualización; el listado va por posición y luego por slug") int position) {

}
