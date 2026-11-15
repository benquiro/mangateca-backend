package com.mangateca.api.order.application.reporting;

import java.net.URI;
import java.util.List;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * El período del informe no es válido (orden de las fechas o duración máxima, FR-009). Detalle constante; el motivo
 * va en {@code errors[0]}, siempre sobre el campo {@code from}.
 */
public class InvalidReportPeriodException extends ErrorResponseException {

	private static final long serialVersionUID = 1L;

	private static final URI TYPE = URI.create("urn:mangateca:problem:invalid-report-period");

	private static final String DETAIL = "El período del informe no es válido.";

	private static final String FIELD = "from";

	public InvalidReportPeriodException(String message) {
		super(HttpStatus.BAD_REQUEST, problemDetail(message), null);
	}

	/** Elementos de {@code errors}: siempre uno, sobre {@code from}. */
	@SuppressWarnings("unchecked")
	public List<FieldError> errors() {
		return (List<FieldError>) Objects.requireNonNull(getBody().getProperties()).get("errors");
	}

	private static ProblemDetail problemDetail(String message) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, DETAIL);
		problem.setType(TYPE);
		problem.setProperty("errors", List.of(new FieldError(FIELD, message)));
		return problem;
	}

	/** Elemento de {@code errors}, con la misma forma que el que produce Bean Validation. */
	public record FieldError(String field, String message) {

	}

}
