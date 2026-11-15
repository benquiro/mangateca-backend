package com.mangateca.api.identity.web;

import com.mangateca.api.identity.application.UserNotFoundException;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.security.oauth2.jwt.Jwt;

/** Identidad del usuario autenticado, tomada solo del {@code sub} del token. */
final class CurrentUser {

  private CurrentUser() {}

  /** Devuelve el id del {@code sub}; sin token o con un {@code sub} que no es UUID responde 401. */
  static UUID id(@Nullable Jwt jwt) {
    if (jwt == null || jwt.getSubject() == null) {
      throw unauthorized();
    }
    try {
      return UUID.fromString(jwt.getSubject());
    } catch (IllegalArgumentException e) {
      throw unauthorized();
    }
  }

  static UserNotFoundException unauthorized() {
    return new UserNotFoundException();
  }
}
