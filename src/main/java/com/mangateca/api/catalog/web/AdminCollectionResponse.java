package com.mangateca.api.catalog.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import com.mangateca.api.catalog.domain.CollectionStatus;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Colección editorial en cualquier estado, sin su lista de productos")
public record AdminCollectionResponse(UUID id, String slug, String title,
		@Schema(nullable = true) @Nullable String description,
		@Schema(nullable = true) @Nullable String imageUrl, int position, CollectionStatus status, Instant createdAt,
		Instant updatedAt,
		@Schema(description = "Productos de la colección, de cualquier estado de publicación.") long productCount,
		@Schema(description = "Portadas de los primeros productos, en el orden fijado (hasta 2).") List<String> coverUrls) {

}
