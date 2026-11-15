package com.mangateca.api.catalog.application.admin;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** El producto no se puede eliminar. El detalle es constante y no incluye valores del usuario. */
public class ProductNotDeletableException extends ErrorResponseException {

  private static final long serialVersionUID = 1L;

  private static final URI TYPE = URI.create("urn:mangateca:problem:product-not-deletable");
  private static final String DETAIL = "Solo se pueden eliminar productos en borrador.";

  public ProductNotDeletableException() {
    super(HttpStatus.CONFLICT, problemDetail(), null);
  }

  private static ProblemDetail problemDetail() {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, DETAIL);
    problem.setType(TYPE);
    return problem;
  }
}
