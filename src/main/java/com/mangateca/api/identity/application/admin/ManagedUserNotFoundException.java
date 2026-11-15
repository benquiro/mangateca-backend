package com.mangateca.api.identity.application.admin;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** La cuenta administrada no existe (404). Detalle constante, sin datos de la cuenta. */
public final class ManagedUserNotFoundException extends ErrorResponseException {

  private static final long serialVersionUID = 1L;

  private static final URI TYPE = URI.create("urn:mangateca:problem:user-not-found");

  private static final String DETAIL = "La cuenta no existe.";

  public ManagedUserNotFoundException() {
    super(HttpStatus.NOT_FOUND, problemDetail(), null);
  }

  private static ProblemDetail problemDetail() {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, DETAIL);
    problem.setType(TYPE);
    return problem;
  }
}
