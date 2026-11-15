package com.mangateca.api.identity.application.auth;

import com.mangateca.api.identity.domain.TokenState;
import com.mangateca.api.identity.domain.UserRepository;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * Rechaza de inmediato los tokens de acceso de una cuenta bloqueada o cuyo {@code token_version}
 * ya no coincide con el vigente (FR-016). Un sujeto que no es un UUID o no existe conserva el
 * comportamiento previo; un token sin el claim equivale a la version {@code 0}.
 */
@Component
public class AccessTokenStateValidator implements OAuth2TokenValidator<Jwt> {

  static final String TOKEN_VERSION_CLAIM = "token_version";

  private static final OAuth2Error INVALID_TOKEN =
      new OAuth2Error("invalid_token", "The access token is no longer valid", null);

  private final UserRepository userRepository;

  public AccessTokenStateValidator(UserRepository userRepository) {
    this.userRepository = userRepository;
  }

  @Override
  public OAuth2TokenValidatorResult validate(Jwt jwt) {
    Optional<UUID> userId = parse(jwt.getSubject());
    if (userId.isEmpty()) {
      return OAuth2TokenValidatorResult.success();
    }
    Optional<TokenState> state = userRepository.findTokenStateById(userId.get());
    if (state.isEmpty()) {
      return OAuth2TokenValidatorResult.success();
    }
    if (!state.get().enabled() || state.get().tokenVersion() != tokenVersion(jwt)) {
      return OAuth2TokenValidatorResult.failure(INVALID_TOKEN);
    }
    return OAuth2TokenValidatorResult.success();
  }

  private static int tokenVersion(Jwt jwt) {
    Object claim = jwt.getClaim(TOKEN_VERSION_CLAIM);
    return claim instanceof Number number ? number.intValue() : 0;
  }

  private static Optional<UUID> parse(String subject) {
    if (subject == null) {
      return Optional.empty();
    }
    try {
      return Optional.of(UUID.fromString(subject));
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }
}
