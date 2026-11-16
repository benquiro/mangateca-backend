package com.mangateca.api.catalog.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import com.mangateca.api.catalog.domain.CollectionStatus;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Colección editorial en cualquier estado con todos sus productos, publicados o no")
public record AdminCollectionDetailResponse(UUID id, String slug, String title,
		@Schema(nullable = true) @Nullable String description,
		@Schema(nullable = true) @Nullable String imageUrl, int position, CollectionStatus status, Instant createdAt,
		Instant updatedAt, List<AdminCollectionProductResponse> products) {

	public AdminCollectionDetailResponse {
		products = List.copyOf(products);
	}

}
