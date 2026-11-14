package com.mangateca.api.review.application;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** El producto no existe o no está publicado (409). */
public class ReviewProductUnavailableException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final String DETAIL = "El producto no está disponible.";

	public ReviewProductUnavailableException() {
		super(HttpStatus.CONFLICT, problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, DETAIL);
		problem.setType(URI.create("urn:mangateca:problem:review-product-unavailable"));
		return problem;
	}

}
