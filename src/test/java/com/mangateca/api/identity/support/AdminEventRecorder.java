package com.mangateca.api.identity.support;

import com.mangateca.api.identity.UserRoleChanged;
import com.mangateca.api.identity.UserStatusChanged;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.context.event.EventListener;

/**
 * Registra los eventos administrativos publicados desde hilos del servidor HTTP (los eventos de
 * {@code @RecordApplicationEvents} solo se capturan en el hilo del test). Se importa con
 * {@code @Import}; el contexto se comparte, asi que cada test filtra por {@code userId}.
 */
public class AdminEventRecorder {

  private final List<UserStatusChanged> statusEvents = new CopyOnWriteArrayList<>();
  private final List<UserRoleChanged> roleEvents = new CopyOnWriteArrayList<>();

  @EventListener
  void on(UserStatusChanged event) {
    statusEvents.add(event);
  }

  @EventListener
  void on(UserRoleChanged event) {
    roleEvents.add(event);
  }

  public List<UserStatusChanged> statusEventsOf(UUID userId) {
    return statusEvents.stream().filter(e -> e.userId().equals(userId)).toList();
  }

  public List<UserRoleChanged> roleEventsOf(UUID userId) {
    return roleEvents.stream().filter(e -> e.userId().equals(userId)).toList();
  }
}
