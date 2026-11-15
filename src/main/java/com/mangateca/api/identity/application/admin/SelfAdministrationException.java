package com.mangateca.api.identity.application.admin;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** Un administrador intento bloquearse o cambiar su propio rol (409). Detalle constante. */
public final class SelfAdministrationException extends ErrorResponseException {

  private static final long serialVersionUID = 1L;

  private static final URI TYPE = URI.create("urn:mangateca:problem:self-administration");

  private static final String DETAIL =
      "Un administrador no puede bloquear su cuenta ni cambiar su rol.";

  public SelfAdministrationException() {
    super(HttpStatus.CONFLICT, problemDetail(), null);
  }

  private static ProblemDetail problemDetail() {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, DETAIL);
    problem.setType(TYPE);
    return problem;
  }
}
