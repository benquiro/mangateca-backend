package com.mangateca.api.catalog.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import com.mangateca.api.catalog.domain.ProductType;
import com.mangateca.api.catalog.web.SeriesResponse.NextVolumeResponse;

/** Detalle administrativo de una serie con metadatos agregados y recuento de productos (puntos 1 y 14). */
public record AdminSeriesResponse(UUID id, String name, String description, @Schema(nullable = true) @Nullable ProductType type,
		List<NamedResponse> genres, List<NamedResponse> authors, @Schema(nullable = true) @Nullable NamedResponse publisher,
		long volumeCount, long productCount, @Schema(nullable = true) @Nullable String coverUrl, @Schema(nullable = true) @Nullable NextVolumeResponse nextVolume) {
}
