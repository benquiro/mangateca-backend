package com.mangateca.api.order.application.payment;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** La orden ya tiene un intento de pago pendiente con otra clave de idempotencia (FR-005, R10). */
public class PaymentInProgressException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final URI TYPE = URI.create("urn:mangateca:problem:payment-in-progress");

	private static final String DETAIL = "Ya existe un pago en proceso para esta orden.";

	public PaymentInProgressException() {
		super(HttpStatus.CONFLICT, problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, DETAIL);
		problem.setType(TYPE);
		return problem;
	}

}
