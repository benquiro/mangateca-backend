package com.mangateca.api.contact.application;

import java.net.URI;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** El mensaje de contacto no existe (404). */
public class ContactMessageNotFoundException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	public ContactMessageNotFoundException() {
		super(HttpStatus.NOT_FOUND, problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Recurso no encontrado.");
		problem.setType(URI.create("about:blank"));
		problem.setTitle(HttpStatus.NOT_FOUND.getReasonPhrase());
		return problem;
	}

}
