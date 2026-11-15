package com.mangateca.api.identity.application.profile;

import com.mangateca.api.identity.application.UserNotFoundException;
import com.mangateca.api.identity.domain.PhoneChange;
import com.mangateca.api.identity.domain.User;
import com.mangateca.api.identity.domain.UserRepository;
import java.time.Clock;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Datos personales del usuario autenticado. Nunca registra el nombre ni el telefono en los logs.
 */
@Service
@PreAuthorize("hasAnyRole('CUSTOMER','ADMIN')")
public class ProfileService {

  private final UserRepository userRepository;
  private final Clock clock;

  public ProfileService(UserRepository userRepository, Clock clock) {
    this.userRepository = userRepository;
    this.clock = clock;
  }

  /** Perfil propio; usuario ausente o deshabilitado responde 401. */
  @Transactional(readOnly = true)
  public User get(UUID userId) {
    return userRepository
        .findById(userId)
        .filter(User::isEnabled)
        .orElseThrow(UserNotFoundException::new);
  }

  /**
   * Actualiza nombre y telefono con la fila del usuario bloqueada (R5), para no pisar el contador
   * de fallos de un inicio de sesion concurrente.
   */
  @Transactional
  public User update(UUID userId, @Nullable String displayName, PhoneChange phone) {
    User user =
        userRepository
            .findByIdForUpdate(userId)
            .filter(User::isEnabled)
            .orElseThrow(UserNotFoundException::new);
    user.updateProfile(displayName, phone, clock.instant());
    return user;
  }
}
