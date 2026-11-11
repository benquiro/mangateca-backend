package com.mangateca.api.order.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.mangateca.api.order.domain.CancellationReason;
import com.mangateca.api.order.domain.OrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Cambio de estado del historial visto por el administrador: el de {@link StatusChangeResponse} más el correo del
 * administrador autor (FR-012). Sin {@code adminId} (research R13).
 */
@Schema(name = "AdminStatusChangeResponse")
public record AdminStatusChangeResponse(OrderStatus status,
		@Schema(nullable = true) @Nullable CancellationReason cancellationReason, Instant changedAt,
		@Schema(nullable = true, maxLength = 500,
				description = "Nota del administrador; null en los cambios del cliente, del sistema o sin nota.") @JsonInclude(JsonInclude.Include.ALWAYS) @Nullable String note,
		@Schema(nullable = true, format = "email",
				description = "Correo del administrador autor al momento del cambio; null si no lo hizo un administrador.") @JsonInclude(JsonInclude.Include.ALWAYS) @Nullable String adminEmail) {
}
