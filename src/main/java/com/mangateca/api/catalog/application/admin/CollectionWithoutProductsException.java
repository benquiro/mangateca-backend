package com.mangateca.api.catalog.application.admin;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** Se pidió publicar una colección sin productos. El detalle es constante (ADR-019). */
public class CollectionWithoutProductsException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final URI TYPE = URI.create("urn:mangateca:problem:collection-without-products");

	private static final String DETAIL = "No se puede publicar una colección sin productos.";

	public CollectionWithoutProductsException() {
		super(HttpStatus.CONFLICT, problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, DETAIL);
		problem.setType(TYPE);
		return problem;
	}

}
