package com.mangateca.api.identity.domain;

import com.mangateca.api.identity.AccountStatus;
import com.mangateca.api.identity.Role;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Cuenta de usuario. Las invariantes se validan en la fabrica {@link #register}. */
@Entity
@Table(name = "users")
public class User {

  private static final int MAX_DISPLAY_NAME = 100;

  @Id
  private UUID id;

  @Column(name = "email", nullable = false, length = 254)
  private String email;

  @Column(name = "display_name", nullable = false, length = 100)
  private String displayName;

  @Column(name = "phone", length = 16)
  private @Nullable String phone;

  @Column(name = "password_hash", nullable = false)
  private String passwordHash;

  @Enumerated(EnumType.STRING)
  @Column(name = "role", nullable = false, length = 20)
  private Role role;

  @Column(name = "enabled", nullable = false)
  private boolean enabled;

  @Column(name = "failed_login_attempts", nullable = false)
  private int failedLoginAttempts;

  @Column(name = "locked_until")
  private @Nullable Instant lockedUntil;

  @Column(name = "token_version", nullable = false)
  private int tokenVersion;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected User() {
    // requerido por JPA; los campos los asigna el proveedor
  }

  private User(
      UUID id, Email email, String displayName, String passwordHash, Role role, Instant now) {
    this.id = id;
    this.email = email.value();
    this.displayName = displayName;
    this.passwordHash = passwordHash;
    this.role = role;
    this.enabled = true;
    this.failedLoginAttempts = 0;
    this.lockedUntil = null;
    this.tokenVersion = 0;
    this.createdAt = now;
    this.updatedAt = now;
  }

  public static User register(
      Email email, String displayName, String passwordHash, Role role, Clock clock) {
    if (email == null || passwordHash == null || passwordHash.isBlank()
        || role == null || clock == null || displayName == null) {
      throw new IllegalArgumentException("User data must not be null or blank");
    }
    return new User(
        UUID.randomUUID(), email, validDisplayName(displayName), passwordHash, role, clock.instant());
  }

  private static String validDisplayName(String displayName) {
    String name = displayName.trim();
    if (name.isEmpty() || name.length() > MAX_DISPLAY_NAME) {
      throw new IllegalArgumentException("Display name must have 1 to 100 characters");
    }
    return name;
  }

  /**
   * Actualiza los datos personales. {@code displayName} {@code null} conserva el actual; otro valor
   * se recorta y debe tener 1 a 100 caracteres. Si algo es invalido no se aplica ningun cambio.
   */
  public void updateProfile(@Nullable String displayName, PhoneChange phoneChange, Instant now) {
    String name = displayName == null ? this.displayName : validDisplayName(displayName);
    this.phone =
        switch (phoneChange) {
          case PhoneChange.Keep keep -> this.phone;
          case PhoneChange.Remove remove -> null;
          case PhoneChange.Set set -> set.phone().value();
        };
    this.displayName = name;
    this.updatedAt = now;
  }

  /**
   * Reemplaza el hash de la contrasena, reinicia el contador de fallos y bloqueo e incrementa
   * {@code tokenVersion} para invalidar de inmediato los tokens de acceso previos (H12).
   */
  public void changePassword(String newHash, Instant now) {
    if (newHash == null || newHash.isBlank()) {
      throw new IllegalArgumentException("Password hash must not be blank");
    }
    this.passwordHash = newHash;
    this.failedLoginAttempts = 0;
    this.lockedUntil = null;
    this.tokenVersion++;
    this.updatedAt = now;
  }

  /**
   * Actualiza de forma transparente el hash almacenado tras un inicio de sesion exitoso cuando el
   * factor de trabajo configurado aumenta (H29); no incrementa {@code tokenVersion}.
   */
  public void upgradePasswordHash(String newHash, Instant now) {
    if (newHash == null || newHash.isBlank()) {
      throw new IllegalArgumentException("Password hash must not be blank");
    }
    this.passwordHash = newHash;
    this.updatedAt = now;
  }

  /**
   * Restablece la contrasena por recuperacion de cuenta (feature 012): delega en
   * {@link #changePassword}, dejando hash nuevo, sin bloqueo e incrementando {@code tokenVersion}
   * para rechazar tokens previos de inmediato (FR-016).
   */
  public void resetPassword(String newHash, Instant now) {
    changePassword(newHash, now);
  }

  public static final int MAX_FAILED_ATTEMPTS = 5;
  public static final int GLOBAL_LOGIN_MAX_FAILED_ATTEMPTS = 20;
  public static final Duration LOCK_DURATION = Duration.ofMinutes(15);

  public boolean isLocked(Instant now) {
    return lockedUntil != null && now.isBefore(lockedUntil);
  }

  public void registerFailedLogin(Instant now) {
    registerFailedLogin(now, MAX_FAILED_ATTEMPTS);
  }

  public void registerFailedLogin(Instant now, int maxFailedAttempts) {
    if (maxFailedAttempts <= 0) {
      throw new IllegalArgumentException("maxFailedAttempts debe ser positivo");
    }
    if (isLocked(now)) {
      this.updatedAt = now;
      return;
    }
    if (lockedUntil != null) {
      // bloqueo vencido: el ciclo de fallos comienza de nuevo
      this.failedLoginAttempts = 0;
      this.lockedUntil = null;
    }
    this.failedLoginAttempts++;
    if (failedLoginAttempts >= maxFailedAttempts) {
      this.lockedUntil = now.plus(LOCK_DURATION);
    }
    this.updatedAt = now;
  }

  public void registerSuccessfulLogin(Instant now) {
    this.failedLoginAttempts = 0;
    this.lockedUntil = null;
    this.updatedAt = now;
  }

  public void disable(Instant now) {
    this.enabled = false;
    this.updatedAt = now;
  }

  /**
   * Bloqueo administrativo: deshabilita la cuenta e invalida los tokens de acceso vigentes
   * incrementando la version. Idempotente.
   *
   * @return {@code true} si la cuenta estaba habilitada y paso a bloqueada
   */
  public boolean block(Instant now) {
    if (!enabled) {
      return false;
    }
    this.enabled = false;
    this.tokenVersion++;
    this.updatedAt = now;
    return true;
  }

  /**
   * Desbloqueo administrativo: habilita la cuenta y reinicia fallos y bloqueo temporal. No toca la
   * version: una cuenta bloqueada no tiene tokens validos y debe iniciar sesion de nuevo.
   *
   * @return {@code true} solo si el estado paso de bloqueada a habilitada
   */
  public boolean unblock(Instant now) {
    boolean statusChanged = !enabled;
    boolean cleared = failedLoginAttempts > 0 || lockedUntil != null;
    if (statusChanged) {
      this.enabled = true;
    }
    if (cleared) {
      this.failedLoginAttempts = 0;
      this.lockedUntil = null;
    }
    if (statusChanged || cleared) {
      this.updatedAt = now;
    }
    return statusChanged;
  }

  /**
   * Cambia el rol e invalida los tokens de acceso vigentes. Nunca altera {@code enabled}.
   *
   * @return {@code true} si el rol era distinto
   */
  public boolean changeRole(Role role, Instant now) {
    if (role == null) {
      throw new IllegalArgumentException("Role must not be null");
    }
    if (this.role == role) {
      return false;
    }
    this.role = role;
    this.tokenVersion++;
    this.updatedAt = now;
    return true;
  }

  public AccountStatus status() {
    return enabled ? AccountStatus.ENABLED : AccountStatus.BLOCKED;
  }

  public boolean isEnabledAdmin() {
    return enabled && role == Role.ADMIN;
  }

  public UUID getId() {
    return id;
  }

  public String getEmail() {
    return email;
  }

  public String getDisplayName() {
    return displayName;
  }

  public Optional<String> getPhone() {
    return Optional.ofNullable(phone);
  }

  public String getPasswordHash() {
    return passwordHash;
  }

  public Role getRole() {
    return role;
  }

  public boolean isEnabled() {
    return enabled;
  }

  public int getTokenVersion() {
    return tokenVersion;
  }

  public int getFailedLoginAttempts() {
    return failedLoginAttempts;
  }

  public @Nullable Instant getLockedUntil() {
    return lockedUntil;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }
}
