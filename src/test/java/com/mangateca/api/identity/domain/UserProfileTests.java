package com.mangateca.api.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mangateca.api.identity.Role;
import com.mangateca.api.identity.domain.PhoneChange.Keep;
import com.mangateca.api.identity.domain.PhoneChange.Remove;
import com.mangateca.api.identity.domain.PhoneChange.Set;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class UserProfileTests {

  private static final Instant CREATED = Instant.parse("2026-01-01T00:00:00Z");
  private static final Instant NOW = Instant.parse("2026-11-11T10:00:00Z");
  private static final PhoneNumber PHONE = new PhoneNumber("+56912345678");

  private static User user() {
    return User.register(
        new Email("ana@example.com"),
        "Ana",
        "{bcrypt}hash",
        Role.CUSTOMER,
        Clock.fixed(CREATED, ZoneOffset.UTC));
  }

  @Test
  @DisplayName("FR-002: el nombre se recorta, se actualiza updatedAt y el telefono no cambia con Keep")
  void shouldTrimDisplayName() {
    User user = user();

    user.updateProfile("  Ana Pérez  ", new Keep(), NOW);

    assertThat(user.getDisplayName()).isEqualTo("Ana Pérez");
    assertThat(user.getUpdatedAt()).isEqualTo(NOW);
    assertThat(user.getPhone()).isEmpty();
  }

  @Test
  @DisplayName("R3: displayName null conserva el nombre")
  void shouldKeepDisplayNameWhenNull() {
    User user = user();

    user.updateProfile(null, new Keep(), NOW);

    assertThat(user.getDisplayName()).isEqualTo("Ana");
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "   "})
  @DisplayName("FR-002: nombre vacio o solo espacios se rechaza sin cambios")
  void shouldRejectBlankDisplayName(String name) {
    User user = user();

    assertThatThrownBy(() -> user.updateProfile(name, new Set(PHONE), NOW))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(user.getDisplayName()).isEqualTo("Ana");
    assertThat(user.getPhone()).isEmpty();
    assertThat(user.getUpdatedAt()).isEqualTo(CREATED);
  }

  @Test
  @DisplayName("FR-002: 101 caracteres tras recortar se rechaza; 1 y 100 son validos")
  void shouldEnforceDisplayNameLength() {
    User user = user();

    assertThatThrownBy(() -> user.updateProfile(" " + "a".repeat(101) + " ", new Keep(), NOW))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(user.getDisplayName()).isEqualTo("Ana");

    user.updateProfile("a", new Keep(), NOW);
    assertThat(user.getDisplayName()).isEqualTo("a");
    user.updateProfile("b".repeat(100), new Keep(), NOW);
    assertThat(user.getDisplayName()).hasSize(100);
  }

  @Test
  @DisplayName("FR-003 / R3: Set registra el telefono, Keep lo conserva y Remove lo elimina")
  void shouldApplyPhoneChanges() {
    User user = user();

    user.updateProfile(null, new Set(PHONE), NOW);
    assertThat(user.getPhone()).isEqualTo(Optional.of("+56912345678"));

    user.updateProfile(null, new Keep(), NOW);
    assertThat(user.getPhone()).isEqualTo(Optional.of("+56912345678"));

    user.updateProfile(null, new Remove(), NOW);
    assertThat(user.getPhone()).isEmpty();
  }

  @Test
  @DisplayName("FR-016: changePassword reemplaza el hash y reinicia el contador y el bloqueo")
  void shouldResetLockoutOnPasswordChange() {
    User user = user();
    for (int i = 0; i < 3; i++) {
      user.registerFailedLogin(NOW);
    }

    user.changePassword("{bcrypt}nuevo", NOW);

    assertThat(user.getPasswordHash()).isEqualTo("{bcrypt}nuevo");
    assertThat(user.getFailedLoginAttempts()).isZero();
    assertThat(user.getLockedUntil()).isNull();
    assertThat(user.getUpdatedAt()).isEqualTo(NOW);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "  "})
  @DisplayName("FR-016: hash en blanco se rechaza")
  void shouldRejectBlankHash(String hash) {
    User user = user();

    assertThatThrownBy(() -> user.changePassword(hash, NOW))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(user.getPasswordHash()).isEqualTo("{bcrypt}hash");
  }

  @Test
  @DisplayName("FR-004 / FR-017: email, rol y estado no cambian con ninguna operacion")
  void shouldNotChangeEmailRoleOrEnabled() {
    User user = user();

    user.updateProfile("Otra", new Set(PHONE), NOW);
    user.changePassword("{bcrypt}nuevo", NOW);

    assertThat(user.getEmail()).isEqualTo("ana@example.com");
    assertThat(user.getRole()).isEqualTo(Role.CUSTOMER);
    assertThat(user.isEnabled()).isTrue();
  }
}
