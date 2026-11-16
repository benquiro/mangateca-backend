package com.mangateca.api.order.domain;

/** La solicitud de devolución no admite la operación en su estado actual. Sin estado HTTP: la aplicación la traduce. */
public class ReturnTransitionException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public ReturnTransitionException() {
		super("La solicitud de devolución no admite esta operación en su estado actual.");
	}

}
