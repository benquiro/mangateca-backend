package com.mangateca.api.identity;

import com.mangateca.api.identity.domain.UserEmail;
import com.mangateca.api.identity.domain.UserRepository;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * API pública de {@code identity}: única vía para leer correos fuera del módulo (feature 012, FR-031). Solo
 * devuelve cuentas habilitadas con rol {@code CUSTOMER}; una cuenta bloqueada o inexistente simplemente no aparece.
 */
@Service
@Transactional(readOnly = true)
public class CustomerEmails {

  private final UserRepository userRepository;

  public CustomerEmails(UserRepository userRepository) {
    this.userRepository = userRepository;
  }

  /** Correo por ID de las cuentas habilitadas CUSTOMER entre {@code ids}; una colección vacía no consulta. */
  public Map<UUID, String> findEnabled(Collection<UUID> ids) {
    if (ids.isEmpty()) {
      return Map.of();
    }
    Map<UUID, String> emails = new HashMap<>();
    for (UserEmail account : userRepository.findEnabledCustomerEmailsByIdIn(ids)) {
      emails.put(account.id(), account.email());
    }
    return Map.copyOf(emails);
  }
}
