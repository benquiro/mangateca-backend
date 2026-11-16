package com.mangateca.api.order.application.returns;

import org.springframework.http.HttpStatus;

/** La orden aún no está entregada, así que no admite devoluciones (FR-025). */
public class OrderNotDeliveredException extends ReturnProblemException {

	private static final long serialVersionUID = 1L;

	public OrderNotDeliveredException() {
		super(HttpStatus.CONFLICT, "order-not-delivered", "La orden aún no fue entregada.");
	}

}
