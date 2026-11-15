package com.mangateca.api.catalog.application.admin;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** El número de volumen ya existe en la serie. El detalle es constante y no incluye valores del usuario. */
public class VolumeAlreadyInUseException extends ErrorResponseException {

  private static final long serialVersionUID = 1L;

  private static final URI TYPE = URI.create("urn:mangateca:problem:volume-already-in-use");
  private static final String DETAIL = "El número de volumen ya está en uso en la serie.";

  public VolumeAlreadyInUseException() {
    super(HttpStatus.CONFLICT, problemDetail(), null);
  }

  private static ProblemDetail problemDetail() {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, DETAIL);
    problem.setType(TYPE);
    return problem;
  }
}
