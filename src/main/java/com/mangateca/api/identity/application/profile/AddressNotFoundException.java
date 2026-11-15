package com.mangateca.api.identity.application.profile;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * Direccion inexistente o de otro usuario: ambas responden el mismo cuerpo (FR-013). El detalle es
 * constante y no incluye el identificador.
 */
public class AddressNotFoundException extends ErrorResponseException {

  private static final long serialVersionUID = 1L;

  private static final URI TYPE = URI.create("urn:mangateca:problem:address-not-found");
  private static final String DETAIL = "Dirección no encontrada.";

  public AddressNotFoundException() {
    super(HttpStatus.NOT_FOUND, problemDetail(), null);
  }

  private static ProblemDetail problemDetail() {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, DETAIL);
    problem.setType(TYPE);
    return problem;
  }
}
