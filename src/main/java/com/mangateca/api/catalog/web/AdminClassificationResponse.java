package com.mangateca.api.catalog.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Elemento con nombre y recuento total de productos asociados en administración (punto 14). */
public record AdminClassificationResponse(UUID id, String name, long productCount,
		@Schema(nullable = true, description = "Biografía del autor; nula si no la tiene y siempre nula en editoriales y géneros.") @Nullable String biography,
		@Schema(nullable = true, description = "Descripción de la editorial; nula si no la tiene y siempre nula en autores y géneros.") @Nullable String description,
		@Schema(nullable = true, description = "Imagen https del autor o la editorial; nula si no la tiene.") @Nullable String imageUrl) {

	public AdminClassificationResponse(UUID id, String name, long productCount) {
		this(id, name, productCount, null, null, null);
	}

}
