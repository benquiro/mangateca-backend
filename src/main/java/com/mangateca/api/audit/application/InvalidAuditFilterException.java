package com.mangateca.api.audit.application;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** La combinación de filtros de la consulta no es válida. El detalle es constante. */
public class InvalidAuditFilterException extends ErrorResponseException {

  private static final long serialVersionUID = 1L;

  private static final URI TYPE = URI.create("urn:mangateca:problem:invalid-audit-filter");
  private static final String DETAIL = "El filtro de auditoría no es válido.";

  public InvalidAuditFilterException() {
    super(HttpStatus.BAD_REQUEST, problemDetail(), null);
  }

  private static ProblemDetail problemDetail() {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, DETAIL);
    problem.setType(TYPE);
    return problem;
  }
}
