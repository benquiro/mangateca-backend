package com.mangateca.api.catalog.web;

import java.util.List;

import org.jspecify.annotations.Nullable;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Colección editorial publicada con sus productos publicados, en el orden fijado")
public record CollectionResponse(
		@Schema(description = "Identificador legible, único", example = "coleccionismo") String slug, String title,
		@Schema(nullable = true) @Nullable String description,
		@Schema(description = "Imagen https", nullable = true) @Nullable String imageUrl, int position,
		@Schema(description = "Productos publicados (hasta 50), en el orden de la colección; el mismo resumen que `listProducts`") List<ProductSummaryResponse> products) {

	public CollectionResponse {
		products = List.copyOf(products);
	}

}
