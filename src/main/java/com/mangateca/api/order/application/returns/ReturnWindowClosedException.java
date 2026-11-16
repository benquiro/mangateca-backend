package com.mangateca.api.order.application.returns;

import org.springframework.http.HttpStatus;

/** Pasaron más de 10 días desde la entrega (FR-025). */
public class ReturnWindowClosedException extends ReturnProblemException {

	private static final long serialVersionUID = 1L;

	public ReturnWindowClosedException() {
		super(HttpStatus.CONFLICT, "return-window-closed", "El plazo para solicitar la devolución terminó.");
	}

}
