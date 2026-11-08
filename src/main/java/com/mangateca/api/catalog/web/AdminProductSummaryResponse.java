package com.mangateca.api.catalog.web;

import com.mangateca.api.catalog.domain.ProductType;
import com.mangateca.api.catalog.domain.PublicationStatus;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Tarjeta administrativa de producto del listado: tarjeta pública más estado y versión. */
public record AdminProductSummaryResponse(UUID id, String title, ProductType type, List<NamedResponse> authors,
		long price, String coverUrl, @Nullable NamedResponse series, @Nullable Integer volumeNumber,
		PublicationStatus status, long version) {
}
