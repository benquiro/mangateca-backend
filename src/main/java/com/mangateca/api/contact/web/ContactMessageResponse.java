package com.mangateca.api.contact.web;

import com.mangateca.api.contact.domain.ContactMessageStatus;
import com.mangateca.api.contact.domain.ContactSubject;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Mensaje de contacto completo, tal como lo ve el administrador. */
public record ContactMessageResponse(UUID id, String name, String email, ContactSubject subject,
		@Schema(nullable = true) @Nullable UUID orderId, @Schema(nullable = true) @Nullable UUID productId,
		@Schema(nullable = true,
				description = "Cuenta del remitente; `null` si escribió sin sesión.") @Nullable UUID userId,
		String message, ContactMessageStatus status, Instant createdAt, @Schema(nullable = true) @Nullable Instant handledAt) {
}
