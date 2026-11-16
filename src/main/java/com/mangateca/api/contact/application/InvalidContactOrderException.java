package com.mangateca.api.contact.application;

import java.net.URI;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** El pedido indicado en el mensaje de contacto no pertenece al usuario autenticado (400). */
public class InvalidContactOrderException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	public record FieldError(String field, String message) {
	}

	public InvalidContactOrderException() {
		super(HttpStatus.BAD_REQUEST, problemDetail(), null);
	}

	private static ProblemDetail problemDetail() {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
				"La petición contiene campos inválidos.");
		problem.setType(URI.create("about:blank"));
		problem.setTitle(HttpStatus.BAD_REQUEST.getReasonPhrase());
		problem.setProperty("errors",
				List.of(new FieldError("orderId", "El pedido indicado no pertenece al usuario.")));
		return problem;
	}

}
