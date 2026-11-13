package com.mangateca.api.review.application;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** El cliente ya reseñó el producto (409). */
public class ReviewAlreadyExistsException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final String DETAIL = "Ya reseñaste este producto.";

	public ReviewAlreadyExistsException() {
		super(HttpStatus.CONFLICT, problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, DETAIL);
		problem.setType(URI.create("urn:mangateca:problem:review-already-exists"));
		return problem;
	}

}
