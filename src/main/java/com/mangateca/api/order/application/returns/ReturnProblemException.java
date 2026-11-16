package com.mangateca.api.order.application.returns;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * Base de los errores de devoluciones con tipo propio ({@code urn:mangateca:problem:<slug>}, ADR-019). Los detalles son
 * constantes: nunca incluyen valores del cliente.
 */
abstract class ReturnProblemException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	ReturnProblemException(HttpStatus status, String slug, String detail) {
		super(status, problemDetail(status, slug, detail), null);
	}

	private static ProblemDetail problemDetail(HttpStatus status, String slug, String detail) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
		problem.setType(URI.create("urn:mangateca:problem:" + slug));
		return problem;
	}

}
