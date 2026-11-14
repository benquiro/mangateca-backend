package com.mangateca.api.review.application;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** El cliente no tiene una orden entregada con el producto (409). */
public class ProductNotReceivedException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final String DETAIL = "No has recibido este producto.";

	public ProductNotReceivedException() {
		super(HttpStatus.CONFLICT, problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, DETAIL);
		problem.setType(URI.create("urn:mangateca:problem:review-product-not-received"));
		return problem;
	}

}
