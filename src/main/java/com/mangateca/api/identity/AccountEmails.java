package com.mangateca.api.identity;

import com.mangateca.api.identity.domain.UserRepository;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * API pública de {@code identity}: resuelve el correo de una cuenta habilitada por su identificador
 * ({@code sub} del token) sin exponer PII como claim en el JWT (H29).
 */
@Service
@Transactional(readOnly = true)
public class AccountEmails {

  private final UserRepository userRepository;

  public AccountEmails(UserRepository userRepository) {
    this.userRepository = userRepository;
  }

  /** Correo actual de la cuenta habilitada {@code userId}, o vacío si no existe o está bloqueada. */
  public Optional<String> findEnabledEmailById(UUID userId) {
    return userRepository.findEnabledEmailById(userId);
  }
}
