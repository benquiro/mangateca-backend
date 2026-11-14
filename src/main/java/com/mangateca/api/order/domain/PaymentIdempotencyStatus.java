package com.mangateca.api.order.domain;

/** Estado de una clave de idempotencia en {@code payment_idempotency_keys} (FR-012, FR-014, R7). */
public enum PaymentIdempotencyStatus {

	IN_PROGRESS, COMPLETED

}
