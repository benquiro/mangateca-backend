package com.mangateca.api.order.application.returns;

import org.springframework.http.HttpStatus;

/** Alguna unidad pedida ya está incluida en una solicitud que no fue rechazada (FR-025). */
public class ReturnUnitsUnavailableException extends ReturnProblemException {

	private static final long serialVersionUID = 1L;

	public ReturnUnitsUnavailableException() {
		super(HttpStatus.CONFLICT, "return-units-unavailable",
				"Alguna de las unidades ya está incluida en otra solicitud de devolución.");
	}

}
