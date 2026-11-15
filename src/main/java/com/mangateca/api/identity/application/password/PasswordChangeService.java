package com.mangateca.api.identity.application.password;

import com.mangateca.api.identity.PasswordChanged;
import com.mangateca.api.identity.application.UserNotFoundException;
import com.mangateca.api.identity.application.auth.AccessTokenIssuer;
import com.mangateca.api.identity.application.auth.AccountLockedException;
import com.mangateca.api.identity.domain.PasswordRecoveryTokenRepository;
import com.mangateca.api.identity.domain.RefreshTokenRepository;
import com.mangateca.api.identity.domain.User;
import com.mangateca.api.identity.domain.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.ErrorResponseException;

/**
 * Cambio de contrasena del usuario autenticado (research R8). Comparte contador y bloqueo con el
 * inicio de sesion. Nunca registra contrasenas ni hashes.
 */
@Service
@PreAuthorize("hasAnyRole('CUSTOMER','ADMIN')")
public class PasswordChangeService {

  private final UserRepository userRepository;
  private final RefreshTokenRepository refreshTokenRepository;
  private final PasswordRecoveryTokenRepository recoveryTokenRepository;
  private final PasswordEncoder passwordEncoder;
  private final AccessTokenIssuer accessTokenIssuer;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  public PasswordChangeService(
      UserRepository userRepository,
      RefreshTokenRepository refreshTokenRepository,
      PasswordRecoveryTokenRepository recoveryTokenRepository,
      PasswordEncoder passwordEncoder,
      AccessTokenIssuer accessTokenIssuer,
      ApplicationEventPublisher events,
      Clock clock) {
    this.userRepository = userRepository;
    this.refreshTokenRepository = refreshTokenRepository;
    this.recoveryTokenRepository = recoveryTokenRepository;
    this.passwordEncoder = passwordEncoder;
    this.accessTokenIssuer = accessTokenIssuer;
    this.events = events;
    this.clock = clock;
  }

  /**
   * Cambia la contrasena con la fila del usuario bloqueada (R5). Un fallo de la actual confirma el
   * contador ({@code noRollbackFor}); un cambio exitoso revoca todas las sesiones de renovacion e
   * invalida de inmediato los tokens de acceso previos devolviendo uno vigente para quien ejecuto
   * el cambio (H12).
   */
  @Transactional(noRollbackFor = InvalidCurrentPasswordException.class)
  public AccessTokenIssuer.IssuedAccessToken change(
      UUID userId, String currentPassword, String newPassword) {
    User user =
        userRepository
            .findByIdForUpdate(userId)
            .filter(User::isEnabled)
            .orElseThrow(UserNotFoundException::new);
    Instant now = clock.instant();
    if (user.isLocked(now)) {
      Instant lockedUntil = Objects.requireNonNull(user.getLockedUntil());
      throw new AccountLockedException(Duration.between(now, lockedUntil));
    }
    if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
      user.registerFailedLogin(now);
      throw new InvalidCurrentPasswordException();
    }
    if (newPassword.equals(currentPassword)) {
      throw new SamePasswordException();
    }
    if (!PasswordPolicy.isValid(newPassword)) {
      // defensa en profundidad: sin mensaje ni causa para no filtrar datos del cliente
      throw new ErrorResponseException(HttpStatus.BAD_REQUEST);
    }
    user.changePassword(Objects.requireNonNull(passwordEncoder.encode(newPassword)), now);
    refreshTokenRepository.revokeAllByUser(userId, now);
    // FR-017 (feature 012): un enlace de recuperacion emitido antes del cambio deja de servir; sin aviso por correo.
    recoveryTokenRepository.invalidateLiveByUser(userId, now);
    events.publishEvent(new PasswordChanged(userId, now));
    return accessTokenIssuer.issue(
        user.getId(), user.getRole(), user.getEmail(), user.getTokenVersion());
  }
}
