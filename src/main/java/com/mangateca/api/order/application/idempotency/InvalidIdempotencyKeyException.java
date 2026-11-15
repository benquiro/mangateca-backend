package com.mangateca.api.order.application.idempotency;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * Falta la cabecera {@code Idempotency-Key} o no cumple {@code ^[\x21-\x7E]{1,64}$} (FR-011, R7).
 */
public class InvalidIdempotencyKeyException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final URI TYPE = URI.create("urn:mangateca:problem:invalid-idempotency-key");

	private static final String DETAIL = "La cabecera Idempotency-Key es obligatoria y debe tener entre 1 y 64 caracteres ASCII imprimibles sin espacios.";

	public InvalidIdempotencyKeyException() {
		super(HttpStatus.BAD_REQUEST, problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, DETAIL);
		problem.setType(TYPE);
		return problem;
	}

}
