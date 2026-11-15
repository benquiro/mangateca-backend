package com.mangateca.api.order.application.payment;

import java.util.Objects;

/** Estado actual de un pago reportado por la pasarela (FR-023, R1). */
public record GatewayPayment(String paymentId, GatewayPaymentStatus status) {

	public GatewayPayment {
		Objects.requireNonNull(paymentId, "paymentId");
		Objects.requireNonNull(status, "status");
	}

}
