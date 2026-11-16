package com.mangateca.api.order.application.returns;

import java.net.URI;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** Datos de la devolución inválidos respecto de la orden o del estado; mismo formato por campo que la validación. */
public class InvalidReturnRequestException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final String DETAIL = "La petición contiene campos inválidos.";

	/** Error por campo con el mismo formato JSON que los errores de validación. */
	public record FieldError(String field, String message) {
	}

	public InvalidReturnRequestException(List<FieldError> errors) {
		super(HttpStatus.BAD_REQUEST, problemDetail(errors), null);
	}

	private static ProblemDetail problemDetail(List<FieldError> errors) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, DETAIL);
		problem.setType(URI.create("about:blank"));
		problem.setTitle(HttpStatus.BAD_REQUEST.getReasonPhrase());
		problem.setProperty("errors", List.copyOf(errors));
		return problem;
	}

}
