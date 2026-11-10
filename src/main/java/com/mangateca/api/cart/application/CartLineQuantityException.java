package com.mangateca.api.cart.application;

import java.net.URI;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * La cantidad resultante de la línea queda fuera de 1..10. Mismo cuerpo que un error de Bean Validation sobre
 * {@code quantity}, sin valores del usuario.
 */
public class CartLineQuantityException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	static final String MESSAGE = "la cantidad de la línea debe estar entre 1 y 10";

	public CartLineQuantityException() {
		super(HttpStatus.BAD_REQUEST, problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
				"La petición contiene campos inválidos.");
		problem.setType(URI.create("about:blank"));
		problem.setTitle(HttpStatus.BAD_REQUEST.getReasonPhrase());
		problem.setProperty("errors", List.of(new FieldError("quantity", MESSAGE)));
		return problem;
	}

	/** Elemento de {@code errors}, con la misma forma que el que produce Bean Validation. */
	public record FieldError(String field, String message) {

	}

}
