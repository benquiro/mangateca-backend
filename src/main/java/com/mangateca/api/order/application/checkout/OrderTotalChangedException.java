package com.mangateca.api.order.application.checkout;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** El total esperado por el cliente no coincide con el total vigente del carrito. Detalle constante, sin montos. */
public class OrderTotalChangedException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final URI TYPE = URI.create("urn:mangateca:problem:order-total-changed");

	private static final String DETAIL = "El total del carrito cambió.";

	public OrderTotalChangedException() {
		super(HttpStatus.CONFLICT, problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, DETAIL);
		problem.setType(TYPE);
		return problem;
	}

}
