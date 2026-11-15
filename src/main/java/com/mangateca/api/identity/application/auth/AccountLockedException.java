package com.mangateca.api.identity.application.auth;

import java.net.URI;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * La cuenta esta bloqueada temporalmente al cambiar la contrasena. Fija {@code Retry-After} con los
 * segundos restantes, redondeados hacia arriba y como minimo 1. El detalle es constante.
 */
public final class AccountLockedException extends ErrorResponseException {

  private static final long serialVersionUID = 1L;

  private static final URI TYPE = URI.create("urn:mangateca:problem:account-locked");
  private static final String DETAIL = "La cuenta está bloqueada temporalmente.";

  public AccountLockedException(Duration remaining) {
    super(HttpStatus.TOO_MANY_REQUESTS, problemDetail(), null);
    getHeaders().set(HttpHeaders.RETRY_AFTER, Long.toString(retryAfterSeconds(remaining)));
  }

  private static long retryAfterSeconds(Duration remaining) {
    long seconds = remaining.getSeconds() + (remaining.getNano() > 0 ? 1 : 0);
    return Math.max(1, seconds);
  }

  private static ProblemDetail problemDetail() {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS, DETAIL);
    problem.setType(TYPE);
    return problem;
  }
}
