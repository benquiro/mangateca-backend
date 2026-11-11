package com.mangateca.api.identity.domain;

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

  /** Reemplaza el hash de la contrasena y reinicia el contador de fallos y el bloqueo. */
  public void changePassword(String newHash, Instant now) {
    if (newHash == null || newHash.isBlank()) {
      throw new IllegalArgumentException("Password hash must not be blank");
    }
    this.passwordHash = newHash;
    this.failedLoginAttempts = 0;
    this.lockedUntil = null;
    this.updatedAt = now;
  }

  public static final int MAX_FAILED_ATTEMPTS = 5;
  public static final Duration LOCK_DURATION = Duration.ofMinutes(15);

  public boolean isLocked(Instant now) {
    return lockedUntil != null && now.isBefore(lockedUntil);
  }

  public void registerFailedLogin(Instant now) {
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
    if (failedLoginAttempts >= MAX_FAILED_ATTEMPTS) {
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
