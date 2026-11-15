package com.mangateca.api.order.application.idempotency;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * La misma clave {@code Idempotency-Key} se reutilizó con otra orden o medio de pago (FR-013, R7).
 */
public class IdempotencyKeyReusedException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final URI TYPE = URI.create("urn:mangateca:problem:idempotency-key-reused");

	private static final String DETAIL = "La cabecera Idempotency-Key ya se usó con otra orden o medio de pago.";

	public IdempotencyKeyReusedException() {
		super(HttpStatus.valueOf(422), problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.valueOf(422), DETAIL);
		problem.setType(TYPE);
		return problem;
	}

}
