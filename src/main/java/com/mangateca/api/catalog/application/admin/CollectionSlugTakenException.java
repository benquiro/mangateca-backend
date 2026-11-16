package com.mangateca.api.catalog.application.admin;

import java.net.URI;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** Otra colección ya usa el identificador legible pedido. El detalle es constante (ADR-019). */
public class CollectionSlugTakenException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final URI TYPE = URI.create("urn:mangateca:problem:collection-slug-taken");

	private static final String DETAIL = "Ya existe una colección con ese identificador legible.";

	public CollectionSlugTakenException() {
		super(HttpStatus.CONFLICT, problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, DETAIL);
		problem.setType(TYPE);
		return problem;
	}

}
