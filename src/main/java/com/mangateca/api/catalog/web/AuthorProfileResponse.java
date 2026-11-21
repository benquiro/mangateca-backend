package com.mangateca.api.catalog.web;

import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Ficha pública de un autor")
public record AuthorProfileResponse(UUID id, String name,
		@Schema(description = "Biografía; nula si no se ha completado", nullable = true) @Nullable String biography,
		@Schema(description = "Imagen https; nula si no se ha completado", nullable = true) @Nullable String imageUrl,
		@Schema(description = "Productos con estado PUBLISHED de este autor") long publishedTitleCount,
		@Schema(description = "Títulos publicados por tipo; solo los tipos con al menos un título.") List<TypeTitleCountResponse> titlesByType) {

}
