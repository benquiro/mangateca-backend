package com.mangateca.api.order;

import java.time.Instant;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/** Evento público publicado al aceptar, rechazar o reembolsar una solicitud de devolución (punto 12). */
public record ReturnStatusChangedByAdmin(UUID returnRequestId, UUID orderId, String previousStatus, String newStatus,
		@Nullable String note, @Nullable String refundReference, UUID changedBy, String changedByEmail,
		Instant occurredAt) {
}
