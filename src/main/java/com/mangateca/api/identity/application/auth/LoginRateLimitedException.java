package com.mangateca.api.identity.application.auth;

import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * Thrown when failed login attempts for an {@code (emailHash, clientIp)} pair exceed the configured
 * sliding window without revealing whether the account exists (H11).
 */
public final class LoginRateLimitedException extends ErrorResponseException {

  private static final long serialVersionUID = 1L;

  private static final String DETAIL = "Demasiadas peticiones. Vuelva a intentarlo más tarde.";

  public LoginRateLimitedException(long retryAfterSeconds) {
    super(HttpStatus.TOO_MANY_REQUESTS, problemDetail(), null);
    getHeaders().set(HttpHeaders.RETRY_AFTER, Long.toString(Math.max(1L, retryAfterSeconds)));
  }

  public LoginRateLimitedException(Duration remaining) {
    this(retryAfterSeconds(remaining));
  }

  private static long retryAfterSeconds(Duration remaining) {
    long seconds = remaining.getSeconds() + (remaining.getNano() > 0 ? 1 : 0);
    return Math.max(1L, seconds);
  }

  private static ProblemDetail problemDetail() {
    return ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS, DETAIL);
  }
}
