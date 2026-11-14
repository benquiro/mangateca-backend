package com.mangateca.api.review.application;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** La reseña no admite la operación en su estado actual (409). */
public class ReviewStatusConflictException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final String DETAIL = "La reseña no admite este cambio en su estado actual.";

	public ReviewStatusConflictException() {
		super(HttpStatus.CONFLICT, problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, DETAIL);
		problem.setType(URI.create("urn:mangateca:problem:review-status-conflict"));
		return problem;
	}

}
