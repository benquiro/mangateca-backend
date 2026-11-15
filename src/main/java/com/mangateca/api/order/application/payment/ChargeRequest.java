package com.mangateca.api.order.application.payment;

import com.mangateca.api.catalog.Money;
import java.util.Objects;
import java.util.UUID;

/**
 * Solicitud de cobro enviada al puerto {@link PaymentGateway} (FR-018, R1). {@link #toString()} oculta el token.
 */
public record ChargeRequest(UUID orderId, Money amount, String paymentToken, String idempotencyKey) {

	public ChargeRequest {
		Objects.requireNonNull(orderId, "orderId");
		Objects.requireNonNull(amount, "amount");
		Objects.requireNonNull(paymentToken, "paymentToken");
		Objects.requireNonNull(idempotencyKey, "idempotencyKey");
	}

	@Override
	public String toString() {
		return "ChargeRequest[orderId=" + orderId + ", amount=" + amount + ", paymentToken=***, idempotencyKey="
				+ idempotencyKey + "]";
	}

}
