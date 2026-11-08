package com.mangateca.api.catalog;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * API pública del módulo {@code catalog}, consumida por {@code inventory}: se publica al crear un producto.
 * {@code occurredAt} es la fecha de creación del producto.
 */
public record ProductCreated(UUID productId, Instant occurredAt) {

	public ProductCreated {
		Objects.requireNonNull(productId, "productId");
		Objects.requireNonNull(occurredAt, "occurredAt");
	}

}
