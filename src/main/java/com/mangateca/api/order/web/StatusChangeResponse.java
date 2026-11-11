package com.mangateca.api.order.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.mangateca.api.order.domain.CancellationReason;
import com.mangateca.api.order.domain.OrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Cambio de estado del historial visto por el cliente: la nota del administrador, nunca su identidad (FR-013). Los
 * campos nulos se publican como {@code null}, nunca ausentes.
 */
@Schema(name = "StatusChangeResponse")
public record StatusChangeResponse(OrderStatus status,
		@Schema(nullable = true) @Nullable CancellationReason cancellationReason, Instant changedAt,
		@Schema(nullable = true, maxLength = 500,
				description = "Nota del administrador; null en los cambios del cliente, del sistema o sin nota.") @JsonInclude(JsonInclude.Include.ALWAYS) @Nullable String note) {
}
