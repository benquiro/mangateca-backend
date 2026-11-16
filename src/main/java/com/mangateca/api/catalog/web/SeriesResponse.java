package com.mangateca.api.catalog.web;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import com.mangateca.api.catalog.domain.ProductType;

/** Detalle de una serie con metadatos agregados de sus volúmenes publicados (punto 1). */
public record SeriesResponse(UUID id, String name, String description, @Nullable ProductType type,
		List<NamedResponse> genres, List<NamedResponse> authors, @Nullable NamedResponse publisher,
		long volumeCount, @Nullable String coverUrl, @Nullable NextVolumeResponse nextVolume) {

	public SeriesResponse(UUID id, String name, String description) {
		this(id, name, description, null, List.of(), List.of(), null, 0L, null, null);
	}

	public record NextVolumeResponse(@Nullable Integer volumeNumber, LocalDate publicationDate) {
	}

}
