package com.mangateca.api.identity;

import com.mangateca.api.identity.domain.UserDisplayName;
import com.mangateca.api.identity.domain.UserRepository;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * API pública del módulo {@code identity}, consumida por {@code review}: nombre visible actual de los usuarios, por
 * lote. Nunca expone el correo ni otros datos de la cuenta.
 */
@Service
@Transactional(readOnly = true)
public class UserDisplayNames {

  private final UserRepository userRepository;

  public UserDisplayNames(UserRepository userRepository) {
    this.userRepository = userRepository;
  }

  /** Nombre visible por ID de los usuarios existentes entre {@code ids}; una colección vacía no consulta. */
  public Map<UUID, String> findByIds(Collection<UUID> ids) {
    if (ids.isEmpty()) {
      return Map.of();
    }
    Map<UUID, String> names = new HashMap<>();
    for (UserDisplayName name : userRepository.findDisplayNamesByIdIn(ids)) {
      names.put(name.id(), name.displayName());
    }
    return Map.copyOf(names);
  }
}
