package com.mangateca.api.inventory;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * API pública del módulo {@code inventory}: se publica cuando el stock de un producto pasa de 0 a 1 o más, por un
 * ajuste del administrador o por la liberación de una orden. {@code stockVersion} es la versión del stock tras el
 * cambio y {@code occurredAt} el instante del movimiento. Nunca se publica por una reserva ni si el stock no estaba
 * en 0 (FR-009, FR-010).
 */
public record StockReplenished(UUID productId, long stockVersion, Instant occurredAt) {

	public StockReplenished {
		Objects.requireNonNull(productId, "productId");
		Objects.requireNonNull(occurredAt, "occurredAt");
		if (stockVersion < 1) {
			throw new IllegalArgumentException("stockVersion debe ser mayor o igual que 1");
		}
	}

}
