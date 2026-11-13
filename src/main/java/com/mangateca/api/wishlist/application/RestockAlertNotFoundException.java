package com.mangateca.api.wishlist.application;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** El aviso no existe o no pertenece al solicitante (404, sin revelar cuál de los dos). */
public class RestockAlertNotFoundException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final String DETAIL = "Recurso no encontrado.";

	public RestockAlertNotFoundException() {
		super(HttpStatus.NOT_FOUND, ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, DETAIL), null);
	}

}
