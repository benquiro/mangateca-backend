package com.mangateca.api.catalog.application.admin;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** El ISBN ya pertenece a otro producto. El detalle es constante y no incluye valores del usuario. */
public class IsbnAlreadyInUseException extends ErrorResponseException {

  private static final long serialVersionUID = 1L;

  private static final URI TYPE = URI.create("urn:mangateca:problem:isbn-already-in-use");
  private static final String DETAIL = "El ISBN ya está en uso.";

  public IsbnAlreadyInUseException() {
    super(HttpStatus.CONFLICT, problemDetail(), null);
  }

  private static ProblemDetail problemDetail() {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, DETAIL);
    problem.setType(TYPE);
    return problem;
  }
}
