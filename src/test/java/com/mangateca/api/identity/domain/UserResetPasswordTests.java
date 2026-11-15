package com.mangateca.api.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.identity.Role;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** FR-012, FR-016: el restablecimiento cambia el hash y limpia el bloqueo temporal. */
class UserResetPasswordTests {

  private static final Instant NOW = Instant.parse("2026-11-14T10:00:00Z");

  private static User lockedUser() {
    User user =
        User.register(
            new Email("reset@example.com"),
            "Reset",
            "old-hash",
            Role.CUSTOMER,
            Clock.fixed(NOW, ZoneOffset.UTC));
    for (int i = 0; i < User.MAX_FAILED_ATTEMPTS; i++) {
      user.registerFailedLogin(NOW);
    }
    return user;
  }

  @Test
  @DisplayName("FR-012: resetPassword cambia el hash, pone los fallos a 0 y limpia lockedUntil")
  void resetsHashAttemptsAndLock() {
    User user = lockedUser();
    assertThat(user.isLocked(NOW)).isTrue();
    Instant later = NOW.plusSeconds(60);

    user.resetPassword("new-hash", later);

    assertThat(user.getPasswordHash()).isEqualTo("new-hash");
    assertThat(user.getFailedLoginAttempts()).isZero();
    assertThat(user.getLockedUntil()).isNull();
    assertThat(user.isLocked(later)).isFalse();
    assertThat(user.getUpdatedAt()).isEqualTo(later);
  }

  @Test
  @DisplayName("FR-016 / H12: tanto resetPassword como changePassword incrementan tokenVersion")
  void resetAndChangePasswordBothBumpTokenVersion() {
    User reset = lockedUser();
    User changed = lockedUser();
    int beforeReset = reset.getTokenVersion();
    int beforeChanged = changed.getTokenVersion();

    reset.resetPassword("new-hash", NOW);
    changed.changePassword("new-hash", NOW);

    assertThat(reset.getTokenVersion()).isEqualTo(beforeReset + 1);
    assertThat(changed.getTokenVersion()).isEqualTo(beforeChanged + 1);
  }
}
