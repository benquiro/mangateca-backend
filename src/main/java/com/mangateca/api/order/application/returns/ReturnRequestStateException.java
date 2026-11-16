package com.mangateca.api.order.application.returns;

import org.springframework.http.HttpStatus;

/** La solicitud de devolución no admite la operación en su estado actual. */
public class ReturnRequestStateException extends ReturnProblemException {

	private static final long serialVersionUID = 1L;

	public ReturnRequestStateException() {
		super(HttpStatus.CONFLICT, "return-request-state",
				"La solicitud de devolución no admite esta operación en su estado actual.");
	}

}
