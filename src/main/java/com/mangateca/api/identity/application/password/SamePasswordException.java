package com.mangateca.api.identity.application.password;

import java.net.URI;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * La nueva contrasena es igual a la actual. Lleva {@code errors[].field = newPassword} con la misma
 * forma que un error de Bean Validation; el detalle es constante y sin valores del usuario.
 */
public class SamePasswordException extends ErrorResponseException {

  private static final long serialVersionUID = 1L;

  private static final URI TYPE = URI.create("urn:mangateca:problem:same-password");
  private static final String DETAIL = "La nueva contraseña debe ser distinta de la actual.";
  static final String MESSAGE = "debe ser distinta de la contraseña actual";

  public SamePasswordException() {
    super(HttpStatus.BAD_REQUEST, problemDetail(), null);
  }

  private static ProblemDetail problemDetail() {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, DETAIL);
    problem.setType(TYPE);
    problem.setProperty("errors", List.of(new FieldError("newPassword", MESSAGE)));
    return problem;
  }

  /** Elemento de {@code errors}, con la misma forma que el que produce Bean Validation. */
  public record FieldError(String field, String message) {}
}
