package com.mangateca.api.newsletter.application;

import java.net.URI;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** El enlace de confirmación no existe, ya se usó o venció (404 genérico: no revela correos, FR-028). */
public class NewsletterLinkInvalidProblem extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final String DETAIL = "El enlace no es válido o ya venció.";

	public NewsletterLinkInvalidProblem() {
		super(HttpStatus.NOT_FOUND, problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, DETAIL);
		problem.setType(URI.create("urn:mangateca:problem:newsletter-link-invalid"));
		problem.setTitle(HttpStatus.NOT_FOUND.getReasonPhrase());
		return problem;
	}

}
