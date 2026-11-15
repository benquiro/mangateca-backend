package com.mangateca.api.identity.application.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.mangateca.api.identity.domain.TokenState;
import com.mangateca.api.identity.domain.UserRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

class AccessTokenStateValidatorTests {

  private static final UUID USER_ID = UUID.randomUUID();

  private final UserRepository userRepository = mock(UserRepository.class);
  private final AccessTokenStateValidator validator = new AccessTokenStateValidator(userRepository);

  private static Jwt jwt(String subject, Integer tokenVersion) {
    Jwt.Builder builder =
        Jwt.withTokenValue("t")
            .header("alg", "RS256")
            .subject(subject)
            .issuedAt(Instant.parse("2026-01-01T00:00:00Z"))
            .expiresAt(Instant.parse("2026-01-01T01:00:00Z"));
    if (tokenVersion != null) {
      builder.claim("token_version", tokenVersion);
    }
    return builder.build();
  }

  @Test
  @DisplayName("FR-016: un sub que no es UUID pasa sin consultar el repositorio")
  void shouldPassWhenSubjectIsNotUuid() {
    OAuth2TokenValidatorResult result = validator.validate(jwt("not-a-uuid", 0));

    assertThat(result.hasErrors()).isFalse();
    verifyNoInteractions(userRepository);
  }

  @Test
  @DisplayName("FR-016: una cuenta inexistente pasa (comportamiento previo)")
  void shouldPassWhenAccountDoesNotExist() {
    when(userRepository.findTokenStateById(any())).thenReturn(Optional.empty());

    assertThat(validator.validate(jwt(USER_ID.toString(), 0)).hasErrors()).isFalse();
  }

  @Test
  @DisplayName("FR-016: una cuenta deshabilitada falla con invalid_token")
  void shouldFailWhenAccountIsDisabled() {
    when(userRepository.findTokenStateById(USER_ID)).thenReturn(Optional.of(new TokenState(false, 0)));

    OAuth2TokenValidatorResult result = validator.validate(jwt(USER_ID.toString(), 0));

    assertThat(result.hasErrors()).isTrue();
    assertThat(result.getErrors()).singleElement().satisfies(e -> assertThat(e.getErrorCode()).isEqualTo("invalid_token"));
    verify(userRepository).findTokenStateById(USER_ID);
  }

  @Test
  @DisplayName("FR-016: una version distinta falla y una igual pasa")
  void shouldCompareTokenVersion() {
    when(userRepository.findTokenStateById(USER_ID)).thenReturn(Optional.of(new TokenState(true, 2)));

    assertThat(validator.validate(jwt(USER_ID.toString(), 1)).hasErrors()).isTrue();
    assertThat(validator.validate(jwt(USER_ID.toString(), 2)).hasErrors()).isFalse();
  }

  @Test
  @DisplayName("FR-016: el claim ausente equivale a 0")
  void shouldTreatMissingClaimAsZero() {
    when(userRepository.findTokenStateById(USER_ID)).thenReturn(Optional.of(new TokenState(true, 0)));
    assertThat(validator.validate(jwt(USER_ID.toString(), null)).hasErrors()).isFalse();

    when(userRepository.findTokenStateById(USER_ID)).thenReturn(Optional.of(new TokenState(true, 1)));
    assertThat(validator.validate(jwt(USER_ID.toString(), null)).hasErrors()).isTrue();
  }
}
