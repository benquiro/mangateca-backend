package com.mangateca.api.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mangateca.api.identity.AccountStatus;
import com.mangateca.api.identity.Role;
import com.mangateca.api.identity.UserRoleChanged;
import com.mangateca.api.identity.UserStatusChanged;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class UserAdministrationTests {

  private static final Instant CREATED = Instant.parse("2026-01-01T10:00:00Z");
  private static final Instant NOW = Instant.parse("2026-01-02T10:00:00Z");
  private static final Instant LATER = Instant.parse("2026-01-03T10:00:00Z");

  private User newUser(Role role) {
    return User.register(
        new Email("admin-tests@example.com"),
        "Admin Tests",
        "hash-placeholder",
        role,
        Clock.fixed(CREATED, ZoneOffset.UTC));
  }

  @Test
  @DisplayName("FR-007 / FR-010: block deshabilita, sube la version y es idempotente")
  void shouldBlockEnabledAccountOnceAndBeIdempotent() {
    User user = newUser(Role.CUSTOMER);

    boolean first = user.block(NOW);
    boolean second = user.block(LATER);

    assertThat(first).isTrue();
    assertThat(user.isEnabled()).isFalse();
    assertThat(user.getTokenVersion()).isEqualTo(1);
    assertThat(user.getUpdatedAt()).isEqualTo(NOW);
    assertThat(user.getRole()).isEqualTo(Role.CUSTOMER);
    assertThat(second).isFalse();
    assertThat(user.getTokenVersion()).isEqualTo(1);
    assertThat(user.getUpdatedAt()).isEqualTo(NOW);
  }

  @Test
  @DisplayName("FR-009 / FR-010: unblock habilita, reinicia fallos y no toca la version")
  void shouldUnblockBlockedAccountWithoutTouchingTokenVersion() {
    User user = newUser(Role.CUSTOMER);
    user.registerFailedLogin(CREATED);
    user.block(NOW);

    boolean changed = user.unblock(LATER);

    assertThat(changed).isTrue();
    assertThat(user.isEnabled()).isTrue();
    assertThat(user.getFailedLoginAttempts()).isZero();
    assertThat(user.getLockedUntil()).isNull();
    assertThat(user.getTokenVersion()).isEqualTo(1);
    assertThat(user.getUpdatedAt()).isEqualTo(LATER);
  }

  @Test
  @DisplayName("FR-010: unblock sobre una cuenta habilitada sin fallos no cambia nada")
  void shouldLeaveEnabledCleanAccountUntouchedOnUnblock() {
    User user = newUser(Role.CUSTOMER);

    boolean changed = user.unblock(NOW);

    assertThat(changed).isFalse();
    assertThat(user.getUpdatedAt()).isEqualTo(CREATED);
    assertThat(user.getTokenVersion()).isZero();
  }

  @Test
  @DisplayName("FR-009: unblock reinicia el bloqueo temporal aunque el estado no cambie")
  void shouldClearTemporaryLockOnUnblockWithoutChangingStatus() {
    User user = newUser(Role.CUSTOMER);
    for (int i = 0; i < User.MAX_FAILED_ATTEMPTS; i++) {
      user.registerFailedLogin(CREATED);
    }
    assertThat(user.isLocked(CREATED)).isTrue();

    boolean changed = user.unblock(CREATED.plusSeconds(60));

    assertThat(changed).isFalse();
    assertThat(user.isEnabled()).isTrue();
    assertThat(user.getFailedLoginAttempts()).isZero();
    assertThat(user.getLockedUntil()).isNull();
    assertThat(user.isLocked(CREATED.plusSeconds(60))).isFalse();
    assertThat(user.getTokenVersion()).isZero();
  }

  @Test
  @DisplayName("FR-011 / FR-013: changeRole cambia el rol, sube la version y no toca enabled")
  void shouldChangeRoleBumpingVersionAndKeepingEnabledFlag() {
    User user = newUser(Role.CUSTOMER);

    boolean changed = user.changeRole(Role.ADMIN, NOW);

    assertThat(changed).isTrue();
    assertThat(user.getRole()).isEqualTo(Role.ADMIN);
    assertThat(user.getTokenVersion()).isEqualTo(1);
    assertThat(user.isEnabled()).isTrue();
    assertThat(user.getUpdatedAt()).isEqualTo(NOW);
  }

  @Test
  @DisplayName("FR-013: changeRole sobre una cuenta bloqueada la mantiene bloqueada")
  void shouldKeepBlockedAccountBlockedWhenRoleChanges() {
    User user = newUser(Role.CUSTOMER);
    user.block(NOW);

    user.changeRole(Role.ADMIN, LATER);

    assertThat(user.isEnabled()).isFalse();
    assertThat(user.getRole()).isEqualTo(Role.ADMIN);
    assertThat(user.getTokenVersion()).isEqualTo(2);
  }

  @Test
  @DisplayName("FR-012: changeRole con el mismo rol no cambia nada")
  void shouldIgnoreRoleChangeToSameRole() {
    User user = newUser(Role.ADMIN);

    boolean changed = user.changeRole(Role.ADMIN, NOW);

    assertThat(changed).isFalse();
    assertThat(user.getTokenVersion()).isZero();
    assertThat(user.getUpdatedAt()).isEqualTo(CREATED);
  }

  @Test
  @DisplayName("changeRole rechaza un rol nulo")
  void shouldRejectNullRole() {
    User user = newUser(Role.CUSTOMER);

    assertThatThrownBy(() -> user.changeRole(null, NOW)).isInstanceOf(IllegalArgumentException.class);
    assertThat(user.getRole()).isEqualTo(Role.CUSTOMER);
  }

  @Test
  @DisplayName("status() e isEnabledAdmin() reflejan estado y rol")
  void shouldExposeStatusAndEnabledAdmin() {
    User customer = newUser(Role.CUSTOMER);
    User admin = newUser(Role.ADMIN);

    assertThat(customer.status()).isEqualTo(AccountStatus.ENABLED);
    assertThat(customer.isEnabledAdmin()).isFalse();
    assertThat(admin.isEnabledAdmin()).isTrue();

    admin.block(NOW);

    assertThat(admin.status()).isEqualTo(AccountStatus.BLOCKED);
    assertThat(admin.isEnabledAdmin()).isFalse();
  }

  @Test
  @DisplayName("FR-020: los eventos rechazan nulos y valores anterior y nuevo iguales")
  void shouldRejectInvalidEvents() {
    UUID id = UUID.randomUUID();

    assertThatThrownBy(
            () -> new UserStatusChanged(id, id, "admin@mangateca.example", null, AccountStatus.BLOCKED, NOW))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(
            () ->
                new UserStatusChanged(
                    id, id, "admin@mangateca.example", AccountStatus.BLOCKED, AccountStatus.BLOCKED, NOW))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> new UserRoleChanged(id, id, "admin@mangateca.example", Role.ADMIN, Role.CUSTOMER, null))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(
            () -> new UserRoleChanged(id, id, "admin@mangateca.example", Role.ADMIN, Role.ADMIN, NOW))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(new UserRoleChanged(id, id, "admin@mangateca.example", Role.CUSTOMER, Role.ADMIN, NOW).current())
        .isEqualTo(Role.ADMIN);
  }

  @Test
  @DisplayName("FR-003: los eventos rechazan el correo del autor nulo o en blanco")
  void shouldRejectMissingOrBlankAuthorEmail() {
    UUID id = UUID.randomUUID();

    assertThatThrownBy(
            () -> new UserStatusChanged(id, id, null, AccountStatus.ENABLED, AccountStatus.BLOCKED, NOW))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(
            () -> new UserStatusChanged(id, id, " ", AccountStatus.ENABLED, AccountStatus.BLOCKED, NOW))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new UserRoleChanged(id, id, null, Role.CUSTOMER, Role.ADMIN, NOW))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new UserRoleChanged(id, id, " ", Role.CUSTOMER, Role.ADMIN, NOW))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(
            new UserStatusChanged(
                    id, id, "admin@mangateca.example", AccountStatus.ENABLED, AccountStatus.BLOCKED, NOW)
                .changedByEmail())
        .isEqualTo("admin@mangateca.example");
  }
}
