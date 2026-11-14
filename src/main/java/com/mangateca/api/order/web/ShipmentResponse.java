package com.mangateca.api.order.web;

import com.mangateca.api.order.domain.Carrier;
import com.mangateca.api.order.domain.TrackingNumber;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/** Datos de despacho de la orden cuando fue enviada con seguimiento (feature 029). */
@Schema(name = "ShipmentResponse")
public record ShipmentResponse(
		@Schema(description = "Código del transportista.") Carrier carrier,
		@Schema(description = "Nombre legible del transportista.", example = "Chilexpress") String carrierName,
		@Schema(minLength = 4, maxLength = 40, pattern = TrackingNumber.PATTERN,
				description = "Número de guía del envío.") String trackingNumber,
		@Schema(description = "Instante en que se despachó la orden.") Instant shippedAt,
		@Schema(format = "uri", description = "URL pública de seguimiento en el portal del transportista.") String trackingUrl) {
}
