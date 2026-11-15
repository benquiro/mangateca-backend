package com.mangateca.api.identity.application.admin;

import com.mangateca.api.identity.AccountStatus;
import com.mangateca.api.identity.Role;
import com.mangateca.api.identity.domain.User;
import java.time.Instant;
import java.util.UUID;

/**
 * Vista administrativa de una cuenta. No expone contrasena, hash, contador de fallos, version de
 * token ni telefono.
 */
public record ManagedUser(
    UUID id,
    String email,
    String displayName,
    Role role,
    AccountStatus status,
    boolean temporarilyLocked,
    Instant createdAt,
    Instant updatedAt) {

  public static ManagedUser of(User user, Instant now) {
    return new ManagedUser(
        user.getId(),
        user.getEmail(),
        user.getDisplayName(),
        user.getRole(),
        user.status(),
        user.isLocked(now),
        user.getCreatedAt(),
        user.getUpdatedAt());
  }
}
