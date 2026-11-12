package com.mangateca.api.identity.web;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * El access token del administrador no trae los datos que exige la operación (p. ej. el claim
 * {@code email}). Mismo problema que el de inventario.
 */
public class IdentityAdminTokenException extends ErrorResponseException {

  private static final long serialVersionUID = 1L;

  private static final String DETAIL = "Token de acceso inválido.";

  public IdentityAdminTokenException() {
    super(HttpStatus.UNAUTHORIZED, problemDetail(), null);
  }

  private static ProblemDetail problemDetail() {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, DETAIL);
    problem.setType(URI.create("about:blank"));
    problem.setTitle(HttpStatus.UNAUTHORIZED.getReasonPhrase());
    return problem;
  }
}
