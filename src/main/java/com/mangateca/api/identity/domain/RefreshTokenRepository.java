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

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

  /**
   * Usuario dueno del token, sin bloquear ni cargar la entidad: permite tomar el candado del
   * usuario antes que el del token y mantener el orden usuario → token del cambio de contrasena.
   */
  @Query("select t.userId from RefreshToken t where t.tokenHash = :tokenHash")
  Optional<UUID> findUserIdByTokenHash(@Param("tokenHash") byte[] tokenHash);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select t from RefreshToken t where t.tokenHash = :tokenHash")
  Optional<RefreshToken> findByTokenHashForUpdate(@Param("tokenHash") byte[] tokenHash);

  @Modifying
  @Query(
      "update RefreshToken t set t.revokedAt = :now"
          + " where t.familyId = :familyId and t.revokedAt is null")
  int revokeFamily(@Param("familyId") UUID familyId, @Param("now") Instant now);

  /** Revoca todas las sesiones de renovacion vigentes del usuario. */
  @Modifying
  @Query(
      "update RefreshToken t set t.revokedAt = :now"
          + " where t.userId = :userId and t.revokedAt is null")
  int revokeAllByUser(@Param("userId") UUID userId, @Param("now") Instant now);

  /** Desvincula referencias {@code replaced_by} desde tokens vigentes hacia tokens a purgar (FR-009). */
  @Modifying
  @Query(
      nativeQuery = true,
      value = """
          UPDATE refresh_tokens
          SET replaced_by = NULL
          WHERE replaced_by IS NOT NULL
            AND replaced_by IN (
                SELECT id FROM refresh_tokens WHERE expires_at < :cutoff
            )
            AND expires_at >= :cutoff""")
  int unlinkReplacedByForExpiredBefore(@Param("cutoff") Instant cutoff);

  /** Elimina todos los refresh tokens cuya expiracion es anterior a {@code cutoff} (FR-008). */
  @Modifying
  @Query(nativeQuery = true, value = "DELETE FROM refresh_tokens WHERE expires_at < :cutoff")
  int deleteExpiredBefore(@Param("cutoff") Instant cutoff);
}
