package com.mangateca.api.audit.domain;

import org.jspecify.annotations.Nullable;

/** Datos adicionales de una entrada; cuáles se admiten depende del tipo de cambio. */
public record AuditContext(
    @Nullable String reason, @Nullable String note, @Nullable String refundReference) {

  /** Sin contexto adicional. */
  public static final AuditContext NONE = new AuditContext(null, null, null);
}
