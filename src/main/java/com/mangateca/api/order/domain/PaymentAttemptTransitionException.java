package com.mangateca.api.order.domain;

/** El intento de pago ya se encuentra en un estado final y no admite transiciones (FR-003, data-model §1). */
public class PaymentAttemptTransitionException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public PaymentAttemptTransitionException() {
		super("El intento de pago ya está resuelto.");
	}

}
