package com.mangateca.api.catalog.application.admin;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** La clasificación está referenciada por algún producto. El detalle es constante y no incluye valores del usuario. */
public class ClassificationInUseException extends ErrorResponseException {

  private static final long serialVersionUID = 1L;

  private static final URI TYPE = URI.create("urn:mangateca:problem:classification-in-use");
  private static final String DETAIL = "La clasificación está en uso por algún producto.";

  public ClassificationInUseException() {
    super(HttpStatus.CONFLICT, problemDetail(), null);
  }

  private static ProblemDetail problemDetail() {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, DETAIL);
    problem.setType(TYPE);
    return problem;
  }
}
