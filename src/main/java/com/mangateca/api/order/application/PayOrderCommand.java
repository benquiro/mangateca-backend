package com.mangateca.api.order.application;

import java.util.Objects;
import java.util.UUID;

/** Pagar una orden propia. {@link #toString()} no expone el token (FR-010). */
public record PayOrderCommand(UUID customerId, UUID orderId, String paymentToken) {

	public PayOrderCommand {
		Objects.requireNonNull(customerId, "customerId");
		Objects.requireNonNull(orderId, "orderId");
		Objects.requireNonNull(paymentToken, "paymentToken");
	}

	@Override
	public String toString() {
		return "PayOrderCommand[customerId=" + customerId + ", orderId=" + orderId + ", paymentToken=***]";
	}

}
