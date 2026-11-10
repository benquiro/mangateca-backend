package com.mangateca.api.cart.application;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** El carrito ya tiene el máximo de productos distintos. El detalle es constante y nunca incluye el stock ni valores del usuario. */
public class CartFullException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final URI TYPE = URI.create("urn:mangateca:problem:cart-full");

	private static final String DETAIL = "El carrito alcanzó el máximo de productos distintos.";

	public CartFullException() {
		super(HttpStatus.CONFLICT, problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, DETAIL);
		problem.setType(TYPE);
		return problem;
	}

}
