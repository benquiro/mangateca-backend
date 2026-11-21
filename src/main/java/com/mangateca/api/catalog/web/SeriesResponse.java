package com.mangateca.api.catalog.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import com.mangateca.api.catalog.domain.ProductType;

/** Detalle de una serie con metadatos agregados de sus volúmenes publicados (punto 1). */
public record SeriesResponse(UUID id, String name, String description, @Schema(nullable = true) @Nullable ProductType type,
		List<NamedResponse> genres, List<NamedResponse> authors, @Schema(nullable = true) @Nullable NamedResponse publisher,
		long volumeCount, @Schema(nullable = true) @Nullable String coverUrl, @Schema(nullable = true) @Nullable NextVolumeResponse nextVolume) {

	public SeriesResponse(UUID id, String name, String description) {
		this(id, name, description, null, List.of(), List.of(), null, 0L, null, null);
	}

	public record NextVolumeResponse(
			@Schema(description = "Producto publicado del tomo anunciado; enlaza su ficha y el aviso de reposición.") UUID productId,
			@Nullable Integer volumeNumber, LocalDate publicationDate) {
	}

}
