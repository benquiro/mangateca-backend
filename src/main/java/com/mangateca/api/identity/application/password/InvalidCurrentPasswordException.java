package com.mangateca.api.identity.application.password;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * La contrasena actual indicada al cambiarla es incorrecta. Es 400 y no 401 para que el cliente no
 * intente renovar ni cerrar la sesion. El detalle es constante.
 */
public class InvalidCurrentPasswordException extends ErrorResponseException {

  private static final long serialVersionUID = 1L;

  private static final URI TYPE = URI.create("urn:mangateca:problem:invalid-current-password");
  private static final String DETAIL = "La contraseña actual es incorrecta.";

  public InvalidCurrentPasswordException() {
    super(HttpStatus.BAD_REQUEST, problemDetail(), null);
  }

  private static ProblemDetail problemDetail() {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, DETAIL);
    problem.setType(TYPE);
    return problem;
  }
}
