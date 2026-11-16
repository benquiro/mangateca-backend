package com.mangateca.api.catalog.application.admin;

import java.net.URI;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** El producto ya tiene una oferta cuyo periodo se solapa con el pedido. El detalle es constante (ADR-019). */
public class OfferOverlapException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final URI TYPE = URI.create("urn:mangateca:problem:offer-overlap");

	private static final String DETAIL = "El producto ya tiene una oferta que se solapa con ese periodo.";

	public OfferOverlapException() {
		super(HttpStatus.CONFLICT, problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, DETAIL);
		problem.setType(TYPE);
		return problem;
	}

}
