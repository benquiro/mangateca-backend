package com.mangateca.api.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Token de recuperación de contraseña de un solo uso, persistido solo como hash SHA-256 (FR-004, research R3).
 * Estados derivados: vigente, usado, invalidado o expirado; un token termina de una sola forma.
 */
@Entity
@Table(name = "password_recovery_tokens")
public class PasswordRecoveryToken {

  /** Validez fija del enlace (FR-004). */
  public static final Duration TTL = Duration.ofMinutes(30);

  /** Máximo de tokens emitidos por cuenta en la última hora (FR-007). */
  public static final int MAX_ISSUED_PER_HOUR = 3;

  private static final int HASH_LENGTH = 32;

  @Id private UUID id;

  @Column(name = "user_id", nullable = false)
  private UUID userId;

  @Column(name = "token_hash", nullable = false)
  private byte[] tokenHash;

  @Column(name = "issued_at", nullable = false)
  private Instant issuedAt;

  @Column(name = "expires_at", nullable = false)
  private Instant expiresAt;

  @Column(name = "used_at")
  private @Nullable Instant usedAt;

  @Column(name = "invalidated_at")
  private @Nullable Instant invalidatedAt;

  protected PasswordRecoveryToken() {
    // requerido por JPA; los campos los asigna el proveedor
  }

  private PasswordRecoveryToken(UUID userId, byte[] tokenHash, Instant now) {
    this.id = UUID.randomUUID();
    this.userId = userId;
    this.tokenHash = tokenHash.clone();
    this.issuedAt = now;
    this.expiresAt = now.plus(TTL);
  }

  public static PasswordRecoveryToken issue(UUID userId, byte[] tokenHash, Instant now) {
    if (userId == null || tokenHash == null || now == null) {
      throw new IllegalArgumentException("Recovery token data must not be null");
    }
    if (tokenHash.length != HASH_LENGTH) {
      throw new IllegalArgumentException("Token hash must have 32 bytes");
    }
    return new PasswordRecoveryToken(userId, tokenHash, now);
  }

  /** Vigente: ni usado, ni invalidado, ni expirado. */
  public boolean isLive(Instant now) {
    return usedAt == null && invalidatedAt == null && now.isBefore(expiresAt);
  }

  /** Consume el token (un solo uso); exige que esté vigente. */
  public void consume(Instant now) {
    if (!isLive(now)) {
      throw new IllegalStateException("Recovery token is not live");
    }
    this.usedAt = now;
  }

  /** Invalida un token no consumido; idempotente y nunca toca uno ya usado. */
  public void invalidate(Instant now) {
    if (usedAt == null && invalidatedAt == null) {
      this.invalidatedAt = now;
    }
  }

  public UUID getId() {
    return id;
  }

  public UUID getUserId() {
    return userId;
  }

  public byte[] getTokenHash() {
    return tokenHash.clone();
  }

  public Instant getIssuedAt() {
    return issuedAt;
  }

  public Instant getExpiresAt() {
    return expiresAt;
  }

  public @Nullable Instant getUsedAt() {
    return usedAt;
  }

  public @Nullable Instant getInvalidatedAt() {
    return invalidatedAt;
  }
}
