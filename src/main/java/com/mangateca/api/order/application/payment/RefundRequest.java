package com.mangateca.api.order.application.payment;

import com.mangateca.api.catalog.Money;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

/**
 * Solicitud de reembolso idempotente enviada al puerto {@link PaymentGateway} (H02). La clave determinista se deriva
 * del intento aprobado para evitar reembolsos duplicados ante reintentos tras un rollback.
 */
public record RefundRequest(UUID orderId, String paymentReference, Money amount, String idempotencyKey) {

	public RefundRequest {
		Objects.requireNonNull(orderId, "orderId");
		if (paymentReference == null || paymentReference.isBlank()) {
			throw new IllegalArgumentException("paymentReference es obligatorio");
		}
		if (amount == null || !amount.isPositive()) {
			throw new IllegalArgumentException("amount debe ser positivo");
		}
		if (idempotencyKey == null || idempotencyKey.isBlank()) {
			throw new IllegalArgumentException("idempotencyKey es obligatorio");
		}
	}

	/** Construye una solicitud con clave determinista ligada al intento de pago aprobado. */
	public static RefundRequest forAttempt(UUID orderId, UUID attemptId, String paymentReference, Money amount) {
		Objects.requireNonNull(attemptId, "attemptId");
		String key = UUID.nameUUIDFromBytes(("refund:" + attemptId).getBytes(StandardCharsets.UTF_8)).toString();
		return new RefundRequest(orderId, paymentReference, amount, key);
	}

}
