package com.mangateca.api.order.domain;

/** La orden no admite la operación en su estado actual. Sin estado HTTP: la aplicación la traduce (research R9). */
public class OrderTransitionException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public OrderTransitionException() {
		super("La orden no admite esta operación en su estado actual.");
	}

}
