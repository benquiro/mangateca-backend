package com.mangateca.api.catalog;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/**
 * API pública del módulo {@code catalog}, consumida por {@code cart}: datos de venta vigentes de un producto (precio en
 * CLP, escala 0), sin exponer la entidad.
 */
public record ProductSaleInfo(UUID id, String title, String coverUrl, BigDecimal price, ProductStatus status) {

	public ProductSaleInfo {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(title, "title");
		Objects.requireNonNull(coverUrl, "coverUrl");
		Objects.requireNonNull(price, "price");
		Objects.requireNonNull(status, "status");
	}

}
