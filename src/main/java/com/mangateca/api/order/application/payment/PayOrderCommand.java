package com.mangateca.api.order.application.payment;

import java.util.Objects;
import java.util.UUID;

/** Pagar una orden propia. {@link #toString()} no expone el token (FR-039). */
public record PayOrderCommand(UUID customerId, UUID orderId, String paymentToken, String idempotencyKey,
		boolean recoverRecordedAttempt) {

	public PayOrderCommand {
		Objects.requireNonNull(customerId, "customerId");
		Objects.requireNonNull(orderId, "orderId");
		Objects.requireNonNull(paymentToken, "paymentToken");
		Objects.requireNonNull(idempotencyKey, "idempotencyKey");
	}

	public PayOrderCommand(UUID customerId, UUID orderId, String paymentToken, String idempotencyKey) {
		this(customerId, orderId, paymentToken, idempotencyKey, false);
	}

	@Override
	public String toString() {
		return "PayOrderCommand[customerId=" + customerId + ", orderId=" + orderId + ", paymentToken=***, idempotencyKey="
				+ idempotencyKey + ", recoverRecordedAttempt=" + recoverRecordedAttempt + "]";
	}

}
