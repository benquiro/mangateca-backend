package com.mangateca.api.audit.domain;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.domain.Specification;

/** Criterios de consulta de entradas; un criterio nulo no filtra. */
public final class AuditEntrySpecifications {

  private AuditEntrySpecifications() {}

  public static Specification<AdminAuditEntry> changeType(@Nullable AuditChangeType type) {
    return (root, query, cb) -> type == null ? null : cb.equal(root.get("changeType"), type);
  }

  public static Specification<AdminAuditEntry> actor(@Nullable UUID actorId) {
    return (root, query, cb) -> actorId == null ? null : cb.equal(root.get("actorId"), actorId);
  }

  /** El recurso se filtra por tipo solo o por tipo e identificador; sin tipo no filtra. */
  public static Specification<AdminAuditEntry> resource(
      @Nullable AuditResourceType type, @Nullable UUID resourceId) {
    return (root, query, cb) ->
        type == null
            ? null
            : resourceId == null
                ? cb.equal(root.get("resourceType"), type)
                : cb.and(
                    cb.equal(root.get("resourceType"), type),
                    cb.equal(root.get("resourceId"), resourceId));
  }

  /** Desde, inclusive. */
  public static Specification<AdminAuditEntry> from(@Nullable Instant from) {
    return (root, query, cb) ->
        from == null ? null : cb.greaterThanOrEqualTo(root.<Instant>get("occurredAt"), from);
  }

  /** Hasta, exclusive. */
  public static Specification<AdminAuditEntry> to(@Nullable Instant to) {
    return (root, query, cb) ->
        to == null ? null : cb.lessThan(root.<Instant>get("occurredAt"), to);
  }
}
