package com.mangateca.api.order.web;

import com.mangateca.api.order.domain.CancellationReason;
import com.mangateca.api.order.domain.OrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/** Cambio de estado del historial. */
@Schema(name = "StatusChangeResponse")
public record StatusChangeResponse(OrderStatus status,
		@Schema(nullable = true) @Nullable CancellationReason cancellationReason, Instant changedAt) {
}
