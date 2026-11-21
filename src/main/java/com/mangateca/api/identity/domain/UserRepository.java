package com.mangateca.api.identity.domain;

import com.mangateca.api.identity.Role;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, UUID>, JpaSpecificationExecutor<User> {

  @Query("select count(u) > 0 from User u where lower(u.email) = lower(:email)")
  boolean existsByEmail(@Param("email") String email);

  @Query("select u from User u where lower(u.email) = lower(:email)")
  Optional<User> findByEmail(@Param("email") String email);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select u from User u where lower(u.email) = lower(:email)")
  Optional<User> findByEmailForUpdate(@Param("email") String email);

  boolean existsByRole(Role role);

  long countByRole(Role role);

  /** Bloquea la fila del usuario para serializar sus cambios de perfil, libreta y contrasena. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select u from User u where u.id = :id")
  Optional<User> findByIdForUpdate(@Param("id") UUID id);

  /**
   * Administradores habilitados con candado de escritura, en orden de {@code id}: serializa las
   * mutaciones administrativas para sostener la salvaguarda del ultimo administrador (FR-015).
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      "select u from User u where u.role = com.mangateca.api.identity.Role.ADMIN"
          + " and u.enabled = true order by u.id")
  List<User> findEnabledAdminsForUpdate();

  /** Estado minimo para validar un token de acceso, sin cargar la entidad. */
  @Query(
      "select new com.mangateca.api.identity.domain.TokenState(u.enabled, u.tokenVersion)"
          + " from User u where u.id = :id")
  Optional<TokenState> findTokenStateById(@Param("id") UUID id);

  /** Nombre visible actual de los usuarios existentes entre {@code ids}, en una sola consulta. */
  @Query(
      "select new com.mangateca.api.identity.domain.UserDisplayName(u.id, u.displayName)"
          + " from User u where u.id in :ids")
  List<UserDisplayName> findDisplayNamesByIdIn(@Param("ids") Collection<UUID> ids);

  /** Correo de las cuentas existentes entre {@code ids}, habilitadas o no, en una sola consulta. */
  @Query("select new com.mangateca.api.identity.domain.UserEmail(u.id, u.email) from User u where u.id in :ids")
  List<UserEmail> findEmailsByIdIn(@Param("ids") Collection<UUID> ids);

  /** Correo de una cuenta habilitada (cualquier rol), sin cargar la entidad (H29). */
  @Query("select u.email from User u where u.id = :id and u.enabled = true")
  Optional<String> findEnabledEmailById(@Param("id") UUID id);

  /** Correo de las cuentas habilitadas con rol CUSTOMER entre {@code ids}, en una sola consulta (feature 012, FR-031). */
  @Query(
      "select new com.mangateca.api.identity.domain.UserEmail(u.id, u.email)"
          + " from User u where u.id in :ids and u.enabled = true"
          + " and u.role = com.mangateca.api.identity.Role.CUSTOMER")
  List<UserEmail> findEnabledCustomerEmailsByIdIn(@Param("ids") Collection<UUID> ids);
}
