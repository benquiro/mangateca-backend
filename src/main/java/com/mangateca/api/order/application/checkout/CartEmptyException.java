package com.mangateca.api.order.application.checkout;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** El carrito del cliente no tiene líneas al crear la orden. Detalle constante. */
public class CartEmptyException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final URI TYPE = URI.create("urn:mangateca:problem:cart-empty");

	private static final String DETAIL = "El carrito está vacío.";

	public CartEmptyException() {
		super(HttpStatus.CONFLICT, problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, DETAIL);
		problem.setType(TYPE);
		return problem;
	}

}
