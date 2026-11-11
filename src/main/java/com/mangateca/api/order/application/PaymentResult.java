package com.mangateca.api.order.application;

/** Resultado de un cobro: aprobado o rechazado, con la referencia de la pasarela (data-model §8). */
public sealed interface PaymentResult permits PaymentResult.Approved, PaymentResult.Declined {

	String reference();

	record Approved(String reference) implements PaymentResult {
	}

	record Declined(String reference) implements PaymentResult {
	}

}
