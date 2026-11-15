package com.mangateca.api.order.application.payment;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** La pasarela de pago no responde; no se registra intento (research R6). Detalle constante. */
public class PaymentGatewayUnavailableException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final URI TYPE = URI.create("urn:mangateca:problem:payment-gateway-unavailable");

	private static final String DETAIL = "La pasarela de pago no está disponible.";

	public PaymentGatewayUnavailableException() {
		super(HttpStatus.SERVICE_UNAVAILABLE, problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, DETAIL);
		problem.setType(TYPE);
		return problem;
	}

}
