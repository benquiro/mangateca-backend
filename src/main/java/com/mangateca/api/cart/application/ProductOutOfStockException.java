package com.mangateca.api.cart.application;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** El producto no tiene unidades disponibles para el carrito. El detalle es constante y nunca incluye el stock ni valores del usuario. */
public class ProductOutOfStockException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final URI TYPE = URI.create("urn:mangateca:problem:product-out-of-stock");

	private static final String DETAIL = "El producto está agotado.";

	public ProductOutOfStockException() {
		super(HttpStatus.CONFLICT, problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, DETAIL);
		problem.setType(TYPE);
		return problem;
	}

}
