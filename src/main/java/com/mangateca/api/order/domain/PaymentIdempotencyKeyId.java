package com.mangateca.api.order.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.util.UUID;

/** Clave compuesta de idempotencia cliente → API: cliente y valor de la cabecera (FR-011). */
@Embeddable
public record PaymentIdempotencyKeyId(@Column(name = "customer_id", nullable = false) UUID customerId,
		@Column(name = "idempotency_key", nullable = false, length = 64) String idempotencyKey) {

}
