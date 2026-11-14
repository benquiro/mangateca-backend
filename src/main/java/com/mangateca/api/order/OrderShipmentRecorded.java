package com.mangateca.api.order;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * API pública del módulo {@code order}, consumida por {@code audit}: se publica dentro de la transacción cuando se
 * registra o corrige el despacho de una orden ({@code <CARRIER> <guía>}, ≤ 61 caracteres). {@code previous} es nulo
 * al despachar por primera vez (o al corregir una orden heredada sin despacho previo).
 */
public record OrderShipmentRecorded(
		UUID orderId,
		@Nullable String previous,
		String current,
		UUID changedBy,
		String changedByEmail,
		Instant occurredAt) {

	public OrderShipmentRecorded {
		Objects.requireNonNull(orderId, "orderId");
		Objects.requireNonNull(current, "current");
		Objects.requireNonNull(changedBy, "changedBy");
		Objects.requireNonNull(changedByEmail, "changedByEmail");
		Objects.requireNonNull(occurredAt, "occurredAt");
		if (current.isBlank()) {
			throw new IllegalArgumentException("current no puede estar en blanco");
		}
		if (previous != null && previous.isBlank()) {
			throw new IllegalArgumentException("previous no puede estar en blanco");
		}
		if (current.equals(previous)) {
			throw new IllegalArgumentException("el despacho anterior y el nuevo no pueden ser iguales");
		}
		if (changedByEmail.isBlank()) {
			throw new IllegalArgumentException("changedByEmail no puede estar en blanco");
		}
	}

}
