package com.mangateca.api.audit.web;

import com.mangateca.api.audit.application.AuditEntryFilter;
import com.mangateca.api.audit.domain.AuditChangeType;
import com.mangateca.api.audit.domain.AuditResourceType;
import io.swagger.v3.oas.annotations.Parameter;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.format.annotation.DateTimeFormat;

/**
 * Filtros de {@code GET /api/v1/admin/audit-entries}. Un tipo desconocido, un UUID o una fecha mal
 * formados fallan en el enlace de datos y responden 400.
 */
@ParameterObject
public record AuditEntrySearchParams(
    @Parameter(description = "Tipo de cambio. Valor desconocido => 400.")
        @Nullable AuditChangeType changeType,
    @Parameter(description = "Administrador autor.") @Nullable UUID actorId,
    @Parameter(description = "Tipo de recurso; solo o junto con `resourceId`.")
        @Nullable AuditResourceType resourceType,
    @Parameter(description = "Identificador del recurso. Exige `resourceType` (sin él, 400).")
        @Nullable UUID resourceId,
    @Parameter(description = "Desde, inclusivo (ISO-8601 con zona).")
        @Nullable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
    @Parameter(description = "Hasta, exclusivo (ISO-8601 con zona).")
        @Nullable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {

  public AuditEntryFilter toFilter() {
    return new AuditEntryFilter(changeType, actorId, resourceType, resourceId, from, to);
  }
}
