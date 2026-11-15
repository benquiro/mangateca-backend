package com.mangateca.api.order.application.idempotency;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * Ya existe una petición de pago en curso con la misma {@code Idempotency-Key} (FR-014, R7).
 */
public class IdempotencyKeyInProgressException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final URI TYPE = URI.create("urn:mangateca:problem:idempotency-key-in-progress");

	private static final String DETAIL = "Ya hay una petición en curso con esta cabecera Idempotency-Key.";

	public IdempotencyKeyInProgressException() {
		super(HttpStatus.CONFLICT, problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, DETAIL);
		problem.setType(TYPE);
		return problem;
	}

}
