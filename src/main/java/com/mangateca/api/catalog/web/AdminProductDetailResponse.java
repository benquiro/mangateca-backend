package com.mangateca.api.catalog.web;

import com.mangateca.api.catalog.domain.ProductType;
import com.mangateca.api.catalog.domain.PublicationStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Detalle administrativo de un producto: incluye estado, versión y fechas de auditoría. */
public record AdminProductDetailResponse(UUID id, String title, ProductType type, String synopsis,
		List<NamedResponse> authors, NamedResponse publisher, List<NamedResponse> genres, @Nullable String isbn,
		String language, int pageCount, LocalDate publicationDate, long price, String coverUrl,
		@Nullable NamedResponse series, @Nullable Integer volumeNumber, PublicationStatus status, long version,
		Instant createdAt, Instant updatedAt, @Nullable Instant firstPublishedAt) {
}
