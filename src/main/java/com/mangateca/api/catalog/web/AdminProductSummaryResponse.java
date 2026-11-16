package com.mangateca.api.catalog.web;

import java.util.List;
import java.util.UUID;

import com.mangateca.api.catalog.domain.ProductType;
import com.mangateca.api.catalog.domain.PublicationStatus;
import org.jspecify.annotations.Nullable;

/** Tarjeta administrativa de producto del listado: incluye stock, editorial, oferta vigente, estado y versión (punto 7). */
public record AdminProductSummaryResponse(UUID id, String title, ProductType type, List<NamedResponse> authors,
		@Nullable NamedResponse publisher, long price, @Nullable OfferResponse offer, int stockQuantity,
		String coverUrl, @Nullable NamedResponse series, @Nullable Integer volumeNumber, PublicationStatus status,
		long version) {

	public AdminProductSummaryResponse(UUID id, String title, ProductType type, List<NamedResponse> authors, long price,
			String coverUrl, @Nullable NamedResponse series, @Nullable Integer volumeNumber, PublicationStatus status,
			long version) {
		this(id, title, type, authors, null, price, null, 0, coverUrl, series, volumeNumber, status, version);
	}

}
