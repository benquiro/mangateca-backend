package com.mangateca.api.identity.application.profile;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** La libreta ya tiene 10 direcciones (FR-008). Detalle constante. */
public class AddressLimitReachedException extends ErrorResponseException {

  private static final long serialVersionUID = 1L;

  private static final URI TYPE = URI.create("urn:mangateca:problem:address-limit-reached");
  private static final String DETAIL = "Se alcanzó el máximo de 10 direcciones.";

  public AddressLimitReachedException() {
    super(HttpStatus.CONFLICT, problemDetail(), null);
  }

  private static ProblemDetail problemDetail() {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, DETAIL);
    problem.setType(TYPE);
    return problem;
  }
}
