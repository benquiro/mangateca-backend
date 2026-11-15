package com.mangateca.api.identity.application.password;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * Token de recuperación desconocido, malformado, expirado, usado, invalidado o de cuenta bloqueada por un
 * administrador. El motivo nunca se revela: todos producen el mismo título y detalle (FR-010, research R12).
 */
public class InvalidRecoveryTokenException extends ErrorResponseException {

  private static final long serialVersionUID = 1L;

  private static final URI TYPE = URI.create("urn:mangateca:problem:invalid-recovery-token");
  private static final String TITLE = "Enlace de recuperación inválido";
  private static final String DETAIL =
      "El enlace de recuperación no es válido o ha expirado. Solicita uno nuevo.";

  public InvalidRecoveryTokenException() {
    super(HttpStatus.BAD_REQUEST, problemDetail(), null);
  }

  private static ProblemDetail problemDetail() {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, DETAIL);
    problem.setType(TYPE);
    problem.setTitle(TITLE);
    return problem;
  }
}
