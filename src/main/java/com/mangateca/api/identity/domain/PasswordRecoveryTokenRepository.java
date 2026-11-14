package com.mangateca.api.identity.domain;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PasswordRecoveryTokenRepository extends JpaRepository<PasswordRecoveryToken, UUID> {

  /** Cuenta dueña del token, sin bloquear: permite tomar antes el candado del usuario (research R12). */
  @Query("select t.userId from PasswordRecoveryToken t where t.tokenHash = :tokenHash")
  Optional<UUID> findUserIdByTokenHash(@Param("tokenHash") byte[] tokenHash);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select t from PasswordRecoveryToken t where t.tokenHash = :tokenHash")
  Optional<PasswordRecoveryToken> findByTokenHashForUpdate(@Param("tokenHash") byte[] tokenHash);

  /** Tokens emitidos para la cuenta desde {@code since} (FR-007): cada token emitido es un mensaje. */
  @Query("select count(t) from PasswordRecoveryToken t where t.userId = :userId and t.issuedAt > :since")
  long countIssuedSince(@Param("userId") UUID userId, @Param("since") Instant since);

  /** Invalida los tokens no consumidos de la cuenta (al emitir, al restablecer y al cambiar desde el perfil). */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      "update PasswordRecoveryToken t set t.invalidatedAt = :now"
          + " where t.userId = :userId and t.usedAt is null and t.invalidatedAt is null")
  int invalidateLiveByUser(@Param("userId") UUID userId, @Param("now") Instant now);
}
