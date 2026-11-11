package com.mangateca.api.order.application;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** La orden no admite la operación en su estado actual (FR-016). Detalle constante. */
public class OrderStatusConflictException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final URI TYPE = URI.create("urn:mangateca:problem:order-status-conflict");

	private static final String DETAIL = "La orden no admite esta operación en su estado actual.";

	public OrderStatusConflictException() {
		super(HttpStatus.CONFLICT, problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, DETAIL);
		problem.setType(TYPE);
		return problem;
	}

}
