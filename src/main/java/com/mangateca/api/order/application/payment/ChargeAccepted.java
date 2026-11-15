package com.mangateca.api.order.application.payment;

import java.util.Objects;

/** Respuesta inmediata a {@link PaymentGateway#charge(ChargeRequest)} (R1). */
public record ChargeAccepted(String paymentId) {

	public ChargeAccepted {
		Objects.requireNonNull(paymentId, "paymentId");
	}

}
