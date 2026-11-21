package com.mangateca.api.contact.web;

import com.mangateca.api.contact.domain.ContactMessageStatus;
import com.mangateca.api.contact.domain.ContactSubject;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Fila del listado de administración: sin el cuerpo del mensaje, que se lee en el detalle. */
public record ContactMessageSummaryResponse(UUID id, String name, String email, ContactSubject subject,
		@Schema(nullable = true) @Nullable UUID orderId, @Schema(nullable = true) @Nullable UUID productId,
		@Schema(nullable = true,
				description = "Cuenta del remitente; `null` si escribió sin sesión.") @Nullable UUID userId,
		ContactMessageStatus status, Instant createdAt, @Schema(nullable = true) @Nullable Instant handledAt,
		@Schema(description = "Primeros caracteres del mensaje (hasta 140, con «…» si se recortó); el texto completo está en el detalle.") String messageExcerpt) {
}
