package com.mangateca.api.order.application.checkout;

import java.net.URI;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * El carrito tiene productos que no se pueden comprar (FR-002). La propiedad {@code lines} lista cada uno con su estado,
 * en el orden del carrito; el detalle es constante y nunca incluye el stock.
 */
public class CartNotPurchasableException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final URI TYPE = URI.create("urn:mangateca:problem:cart-not-purchasable");

	private static final String DETAIL = "El carrito tiene productos que no se pueden comprar.";

	public CartNotPurchasableException(List<UnpurchasableLine> lines) {
		super(HttpStatus.CONFLICT, problemDetail(List.copyOf(lines)), null);
	}

	private static ProblemDetail problemDetail(List<UnpurchasableLine> lines) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, DETAIL);
		problem.setType(TYPE);
		problem.setProperty("lines", lines);
		return problem;
	}

}
