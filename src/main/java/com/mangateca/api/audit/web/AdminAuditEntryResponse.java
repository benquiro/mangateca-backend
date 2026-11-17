package com.mangateca.api.audit.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.mangateca.api.audit.domain.AuditChangeType;
import com.mangateca.api.audit.domain.AuditResourceType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Entrada de auditoría: quién cambió qué, de qué valor a cuál y cuándo. */
public record AdminAuditEntryResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) AuditChangeType changeType,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Actor actor,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Resource resource,
    @Schema(description = "Nulo solo en el precio inicial de un producto.", nullable = true)
        @Nullable String previousValue,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String newValue,
    @Schema(description = "Solo en ajustes de stock: RESTOCK, CORRECTION o LOSS.", nullable = true)
        @Nullable String reason,
    @Schema(description = "Solo en ajustes de stock y cambios de estado de orden.", nullable = true)
        @Nullable String note,
    @Schema(description = "Solo en cancelaciones de órdenes pagadas.", nullable = true)
        @Nullable String refundReference,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant occurredAt) {

  /** Administrador autor, con el correo que tenía en el momento del cambio. */
  public record Actor(
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String email) {}

  /** Recurso afectado. */
  public record Resource(
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) AuditResourceType type,
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
      @Schema(
              description =
                  "Etiqueta legible del recurso (título del producto, número de pedido, nombre de la cuenta o \"Reseña de\" y el título del producto de la reseña).",
              nullable = true)
          @JsonInclude(JsonInclude.Include.ALWAYS)
          @Nullable String label) {

    public Resource(AuditResourceType type, UUID id) {
      this(type, id, null);
    }
  }
}
