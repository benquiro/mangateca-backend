package com.mangateca.api.identity.application;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.ErrorResponseException;

/**
 * El usuario del token no existe o esta deshabilitado. Responde el mismo 401 que {@code GET
 * /api/v1/auth/me} ({@code about:blank} y {@code WWW-Authenticate: Bearer}).
 */
public final class UserNotFoundException extends ErrorResponseException {

  private static final long serialVersionUID = 1L;

  public UserNotFoundException() {
    super(HttpStatus.UNAUTHORIZED);
    getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
  }
}
