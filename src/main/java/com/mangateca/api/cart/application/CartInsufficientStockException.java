package com.mangateca.api.cart.application;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** La cantidad pedida para el carrito supera las unidades disponibles. El detalle es constante y nunca incluye el stock ni valores del usuario. */
public class CartInsufficientStockException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final URI TYPE = URI.create("urn:mangateca:problem:cart-insufficient-stock");

	private static final String DETAIL = "No hay stock suficiente para la cantidad pedida.";

	public CartInsufficientStockException() {
		super(HttpStatus.CONFLICT, problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, DETAIL);
		problem.setType(TYPE);
		return problem;
	}

}
