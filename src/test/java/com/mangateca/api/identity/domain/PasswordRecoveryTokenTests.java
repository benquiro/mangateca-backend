package com.mangateca.api.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** FR-004, FR-005, data-model: estados, expiración, consumo e invalidación del token de recuperación. */
class PasswordRecoveryTokenTests {

  private static final Instant NOW = Instant.parse("2026-11-14T12:00:00Z");

  private static PasswordRecoveryToken issued() {
    return PasswordRecoveryToken.issue(UUID.randomUUID(), new byte[32], NOW);
  }

  @Test
  @DisplayName("issue exige un hash de 32 bytes")
  void requiresA32ByteHash() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> PasswordRecoveryToken.issue(UUID.randomUUID(), new byte[31], NOW));
    assertThatIllegalArgumentException()
        .isThrownBy(() -> PasswordRecoveryToken.issue(UUID.randomUUID(), new byte[33], NOW));
  }

  @Test
  @DisplayName("expires_at = issued_at + 30 min")
  void expiresThirtyMinutesAfterIssue() {
    PasswordRecoveryToken token = issued();

    assertThat(PasswordRecoveryToken.TTL).isEqualTo(Duration.ofMinutes(30));
    assertThat(token.getIssuedAt()).isEqualTo(NOW);
    assertThat(token.getExpiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(30)));
  }

  @Test
  @DisplayName("isLive: vigente hasta el instante de expiración, exclusivo")
  void isLiveUntilExpiry() {
    PasswordRecoveryToken token = issued();

    assertThat(token.isLive(NOW)).isTrue();
    assertThat(token.isLive(token.getExpiresAt().minusMillis(1))).isTrue();
    assertThat(token.isLive(token.getExpiresAt())).isFalse();
  }

  @Test
  @DisplayName("consume exige vigente, fija used_at y no se repite")
  void consumesOnce() {
    PasswordRecoveryToken token = issued();

    token.consume(NOW.plusSeconds(5));

    assertThat(token.getUsedAt()).isEqualTo(NOW.plusSeconds(5));
    assertThat(token.isLive(NOW.plusSeconds(6))).isFalse();
    assertThatIllegalStateException().isThrownBy(() -> token.consume(NOW.plusSeconds(6)));
  }

  @Test
  @DisplayName("consume rechaza un token expirado o invalidado")
  void cannotConsumeExpiredOrInvalidated() {
    PasswordRecoveryToken expired = issued();
    PasswordRecoveryToken invalidated = issued();
    invalidated.invalidate(NOW);

    assertThatIllegalStateException().isThrownBy(() -> expired.consume(expired.getExpiresAt()));
    assertThatIllegalStateException().isThrownBy(() -> invalidated.consume(NOW));
  }

  @Test
  @DisplayName("invalidate es idempotente y no toca un token usado")
  void invalidateIsIdempotentAndSkipsUsed() {
    PasswordRecoveryToken token = issued();
    token.invalidate(NOW);
    token.invalidate(NOW.plusSeconds(10));

    assertThat(token.getInvalidatedAt()).isEqualTo(NOW);
    assertThat(token.isLive(NOW)).isFalse();

    PasswordRecoveryToken used = issued();
    used.consume(NOW);
    used.invalidate(NOW.plusSeconds(10));
    assertThat(used.getInvalidatedAt()).isNull();
    assertThat(used.getUsedAt()).isEqualTo(NOW);
  }

  @Test
  @DisplayName("MAX_ISSUED_PER_HOUR es 3")
  void limitsIssuedTokensPerHour() {
    assertThat(PasswordRecoveryToken.MAX_ISSUED_PER_HOUR).isEqualTo(3);
  }
}
