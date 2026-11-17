package com.mangateca.api.order.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.mangateca.api.order.domain.Carrier;
import com.mangateca.api.order.domain.TrackingNumber;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Entrada inmutable del historial de correcciones del despacho (FR-023, admin only). */
@Schema(name = "ShipmentCorrectionResponse")
public record ShipmentCorrectionResponse(
		@Schema(description = "Identificador del administrador que registró la corrección.") UUID adminId,
		@Schema(format = "email",
				description = "Correo del administrador que registró la corrección.") String adminEmail,
		@Schema(description = "Instante en que se registró la corrección.") Instant correctedAt,
		@Schema(nullable = true, description = "Transportista anterior; null si la orden no tenía despacho previo.") @JsonInclude(JsonInclude.Include.ALWAYS) @Nullable Carrier previousCarrier,
		@Schema(nullable = true, description = "Número de guía anterior; null si la orden no tenía despacho previo.") @JsonInclude(JsonInclude.Include.ALWAYS) @Nullable String previousTrackingNumber,
		@Schema(description = "Transportista corregido.") Carrier carrier,
		@Schema(minLength = 4, maxLength = 40, pattern = TrackingNumber.PATTERN,
				description = "Número de guía corregido.") String trackingNumber) {
}
