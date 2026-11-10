package com.mangateca.api.cart.web;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** El access token no trae un {@code sub} con el UUID del cliente (research R4). */
public class CartTokenException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final String DETAIL = "Token de acceso inválido.";

	public CartTokenException() {
		super(HttpStatus.UNAUTHORIZED, problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, DETAIL);
		problem.setType(URI.create("about:blank"));
		problem.setTitle(HttpStatus.UNAUTHORIZED.getReasonPhrase());
		return problem;
	}

}
