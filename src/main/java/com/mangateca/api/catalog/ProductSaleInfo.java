package com.mangateca.api.catalog;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * API pública del módulo {@code catalog}, consumida por {@code cart}: datos de venta vigentes de un producto (precio en
 * CLP, escala 0), sin exponer la entidad.
 */
public record ProductSaleInfo(UUID id, String title, String coverUrl, BigDecimal price, ProductStatus status,
		@Nullable Offer offer) {

	/** Oferta vigente: {@code price} ya es {@code salePrice}; {@code previousPrice} es el precio anterior (CLP). */
	public record Offer(long salePrice, long previousPrice, Instant endsAt) {

	}

	public ProductSaleInfo(UUID id, String title, String coverUrl, BigDecimal price, ProductStatus status) {
		this(id, title, coverUrl, price, status, null);
	}

	public ProductSaleInfo {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(title, "title");
		Objects.requireNonNull(coverUrl, "coverUrl");
		Objects.requireNonNull(price, "price");
		Objects.requireNonNull(status, "status");
	}

}
