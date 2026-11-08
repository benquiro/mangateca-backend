package com.mangateca.api.inventory.application;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** El ajuste dejaría el stock por debajo de cero. El detalle es constante y no incluye valores del usuario. */
public class InsufficientStockException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final URI TYPE = URI.create("urn:mangateca:problem:insufficient-stock");

	private static final String DETAIL = "El ajuste dejaría el stock bajo cero.";

	public InsufficientStockException() {
		super(HttpStatus.CONFLICT, problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, DETAIL);
		problem.setType(TYPE);
		return problem;
	}

}
