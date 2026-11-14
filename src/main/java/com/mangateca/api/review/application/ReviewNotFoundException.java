package com.mangateca.api.review.application;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** La reseña no existe o no pertenece al solicitante (404, sin revelar cuál de las dos). */
public class ReviewNotFoundException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final String DETAIL = "Recurso no encontrado.";

	public ReviewNotFoundException() {
		super(HttpStatus.NOT_FOUND, problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, DETAIL);
		return problem;
	}

}
