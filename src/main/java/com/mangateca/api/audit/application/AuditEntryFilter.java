package com.mangateca.api.audit.application;

import com.mangateca.api.audit.domain.AuditChangeType;
import com.mangateca.api.audit.domain.AuditResourceType;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Filtros combinables de la consulta. El recurso se filtra por tipo solo o por tipo e identificador; el
 * rango {@code from} (inclusive) {@code to} (exclusive) debe ser no vacío.
 *
 * @throws InvalidAuditFilterException si viene {@code resourceId} sin {@code resourceType} o si {@code from} no es anterior a {@code to}
 */
public record AuditEntryFilter(
    @Nullable AuditChangeType changeType,
    @Nullable UUID actorId,
    @Nullable AuditResourceType resourceType,
    @Nullable UUID resourceId,
    @Nullable Instant from,
    @Nullable Instant to) {

  public AuditEntryFilter {
    if (resourceId != null && resourceType == null) {
      throw new InvalidAuditFilterException();
    }
    if (from != null && to != null && !from.isBefore(to)) {
      throw new InvalidAuditFilterException();
    }
  }
}
