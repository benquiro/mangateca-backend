package com.mangateca.api.identity.application.admin;

import com.mangateca.api.identity.AccountStatus;
import com.mangateca.api.identity.Role;
import com.mangateca.api.identity.UserRoleChanged;
import com.mangateca.api.identity.UserStatusChanged;
import com.mangateca.api.identity.domain.RefreshTokenRepository;
import com.mangateca.api.identity.domain.User;
import com.mangateca.api.identity.domain.UserRepository;
import com.mangateca.api.identity.domain.UserSpecifications;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Administracion de cuentas: listado, detalle, bloqueo y cambio de rol. Solo para ADMIN. Nunca
 * registra correos, nombres, contrasenas ni tokens.
 */
@Service
@PreAuthorize("hasRole('ADMIN')")
public class UserAdministrationService {

  private static final Logger log = LoggerFactory.getLogger(UserAdministrationService.class);

  private final UserRepository userRepository;
  private final RefreshTokenRepository refreshTokenRepository;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  public UserAdministrationService(
      UserRepository userRepository,
      RefreshTokenRepository refreshTokenRepository,
      ApplicationEventPublisher events,
      Clock clock) {
    this.userRepository = userRepository;
    this.refreshTokenRepository = refreshTokenRepository;
    this.events = events;
    this.clock = clock;
  }

  /** Total de cuentas y cuántas son administradoras, en dos conteos. */
  @Transactional(readOnly = true)
  public AccountsSummary summary() {
    return new AccountsSummary(userRepository.count(), userRepository.countByRole(Role.ADMIN));
  }

  /** Resumen de cuentas del panel de usuarios. */
  public record AccountsSummary(long totalAccounts, long adminCount) {}

  /** Una consulta de pagina y una de conteo; {@code q} llega recortado o {@code null}. */
  @Transactional(readOnly = true)
  public Page<ManagedUser> list(
      @Nullable Role role,
      @Nullable AccountStatus status,
      @Nullable String q,
      Pageable pageable) {
    Boolean enabled = status == null ? null : status == AccountStatus.ENABLED;
    Instant now = clock.instant();
    return userRepository
        .findAll(UserSpecifications.of(role, enabled, q), pageable)
        .map(user -> ManagedUser.of(user, now));
  }

  @Transactional(readOnly = true)
  public ManagedUser get(UUID userId) {
    return userRepository
        .findById(userId)
        .map(user -> ManagedUser.of(user, clock.instant()))
        .orElseThrow(ManagedUserNotFoundException::new);
  }

  /**
   * Bloquea o desbloquea una cuenta. Bloquear una cuenta habilitada revoca sus sesiones de
   * renovacion e invalida sus tokens de acceso; repetir la operacion no cambia nada ni publica
   * eventos. Desbloquear tambien reinicia el bloqueo temporal por intentos fallidos.
   */
  @Transactional
  public ManagedUser changeStatus(
      UUID actorId, String actorEmail, UUID userId, AccountStatus target) {
    Locked locked = lockForAdministration(actorId, userId);
    User user = locked.target();
    Instant now = clock.instant();
    if (target == AccountStatus.BLOCKED) {
      if (user.isEnabledAdmin() && locked.enabledAdmins() == 1) {
        throw new LastAdminException();
      }
      if (user.block(now)) {
        refreshTokenRepository.revokeAllByUser(userId, now);
        events.publishEvent(
            new UserStatusChanged(
                userId, actorId, actorEmail, AccountStatus.ENABLED, AccountStatus.BLOCKED, now));
        log.info("Cuenta bloqueada; userId={} actorId={}", userId, actorId);
      }
    } else if (user.unblock(now)) {
      events.publishEvent(
          new UserStatusChanged(
              userId, actorId, actorEmail, AccountStatus.BLOCKED, AccountStatus.ENABLED, now));
      log.info("Cuenta desbloqueada; userId={} actorId={}", userId, actorId);
    }
    return ManagedUser.of(user, now);
  }

  /**
   * Cambia el rol de una cuenta. Un cambio efectivo revoca sus sesiones de renovacion e invalida
   * sus tokens de acceso; el nuevo rol rige desde el proximo inicio de sesion. El mismo rol no
   * cambia nada. Nunca altera el estado de bloqueo.
   */
  @Transactional
  public ManagedUser changeRole(UUID actorId, String actorEmail, UUID userId, Role target) {
    Locked locked = lockForAdministration(actorId, userId);
    User user = locked.target();
    if (user.isEnabledAdmin() && target == Role.CUSTOMER && locked.enabledAdmins() == 1) {
      throw new LastAdminException();
    }
    Role previous = user.getRole();
    Instant now = clock.instant();
    if (user.changeRole(target, now)) {
      refreshTokenRepository.revokeAllByUser(userId, now);
      events.publishEvent(new UserRoleChanged(userId, actorId, actorEmail, previous, target, now));
      log.info("Rol cambiado; userId={} actorId={}", userId, actorId);
    }
    return ManagedUser.of(user, now);
  }

  /** Cuenta objetivo bloqueada y tamano del conjunto de administradores habilitados. */
  private record Locked(User target, int enabledAdmins) {}

  /**
   * Toma los candados en el orden de research R4: cuenta propia (409) sin tocar la BD; conjunto de
   * administradores habilitados en orden de {@code id}; actor fuera del conjunto (403); cuenta
   * objetivo (404). Dos administradores que se bloquean a la vez se serializan en el primer candado.
   */
  private Locked lockForAdministration(UUID actorId, UUID userId) {
    if (actorId.equals(userId)) {
      throw new SelfAdministrationException();
    }
    List<User> admins = userRepository.findEnabledAdminsForUpdate();
    if (admins.stream().noneMatch(admin -> admin.getId().equals(actorId))) {
      throw new AccessDeniedException("Access Denied");
    }
    User target = userRepository.findByIdForUpdate(userId).orElseThrow(ManagedUserNotFoundException::new);
    return new Locked(target, admins.size());
  }
}
