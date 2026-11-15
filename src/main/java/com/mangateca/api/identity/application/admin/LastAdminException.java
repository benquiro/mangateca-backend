package com.mangateca.api.identity.application.admin;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** La operacion dejaria la plataforma sin administradores habilitados (409). Detalle constante. */
public final class LastAdminException extends ErrorResponseException {

  private static final long serialVersionUID = 1L;

  private static final URI TYPE = URI.create("urn:mangateca:problem:last-admin");

  private static final String DETAIL = "Debe quedar al menos un administrador habilitado.";

  public LastAdminException() {
    super(HttpStatus.CONFLICT, problemDetail(), null);
  }

  private static ProblemDetail problemDetail() {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, DETAIL);
    problem.setType(TYPE);
    return problem;
  }
}
