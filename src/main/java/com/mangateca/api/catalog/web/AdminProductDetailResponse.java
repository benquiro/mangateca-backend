package com.mangateca.api.catalog.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mangateca.api.catalog.domain.AuthorRole;
import com.mangateca.api.catalog.domain.ProductType;
import com.mangateca.api.catalog.domain.PublicationStatus;
import org.jspecify.annotations.Nullable;

/** Detalle administrativo de un producto: incluye estado, versión, fechas de auditoría, galería y oferta vigente (punto 8). */
public record AdminProductDetailResponse(UUID id, String title, ProductType type, String synopsis,
		List<NamedResponse> authors, NamedResponse publisher, List<NamedResponse> genres, @Schema(nullable = true) @Nullable String isbn,
		String language, int pageCount, LocalDate publicationDate, long price, @Schema(nullable = true) @Nullable OfferResponse offer,
		String coverUrl, List<ProductImageResponse> images, @Schema(nullable = true) @Nullable NamedResponse series,
		@Schema(nullable = true) @Nullable Integer volumeNumber, PublicationStatus status, long version, Instant createdAt, Instant updatedAt,
		@Schema(nullable = true) @Nullable Instant firstPublishedAt,
		@Schema(description = "Papel de los autores por id de autor; los autores sin entrada no tienen rol.") Map<UUID, AuthorRole> authorRoles) {

	public AdminProductDetailResponse(UUID id, String title, ProductType type, String synopsis,
			List<NamedResponse> authors, NamedResponse publisher, List<NamedResponse> genres, @Nullable String isbn,
			String language, int pageCount, LocalDate publicationDate, long price, String coverUrl,
			@Nullable NamedResponse series, @Nullable Integer volumeNumber, PublicationStatus status, long version,
			Instant createdAt, Instant updatedAt, @Nullable Instant firstPublishedAt) {
		this(id, title, type, synopsis, authors, publisher, genres, isbn, language, pageCount, publicationDate, price,
				null, coverUrl, List.of(), series, volumeNumber, status, version, createdAt, updatedAt,
				firstPublishedAt, Map.of());
	}

}
