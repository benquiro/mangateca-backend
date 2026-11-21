package com.mangateca.api.identity.application.admin;

import com.mangateca.api.identity.UserActivityCounter;
import com.mangateca.api.identity.UserActivityCounter.Metric;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Actividad de una cuenta (pedidos y reseñas), resuelta por los módulos que poseen cada dato. */
@Service
@Transactional(readOnly = true)
public class UserActivityService {

  private final List<UserActivityCounter> counters;

  public UserActivityService(List<UserActivityCounter> counters) {
    this.counters = List.copyOf(counters);
  }

  /** Total del {@code metric} para la cuenta; 0 si ningún módulo lo informa. */
  public long count(UUID userId, Metric metric) {
    return counters.stream()
        .filter(counter -> counter.metric() == metric)
        .mapToLong(counter -> counter.countFor(userId))
        .sum();
  }
}
