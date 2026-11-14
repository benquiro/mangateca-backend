package com.mangateca.api.order.web;

import com.mangateca.api.order.domain.TrackingNumber;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Cuerpo de {@code PUT /api/v1/admin/orders/{orderId}/shipment} para corregir transportista y guía de una orden
 * {@code SHIPPED} (FR-022). {@code trackingNumber} se recorta antes de validar.
 */
@Schema(name = "ShipmentCorrectionRequest")
public record ShipmentCorrectionRequest(
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				allowableValues = { "CHILEXPRESS", "STARKEN", "CORREOS_CHILE", "BLUE_EXPRESS" },
				description = "Transportista corregido.") @NotNull(
						message = "el transportista es obligatorio") @Pattern(
								regexp = "CHILEXPRESS|STARKEN|CORREOS_CHILE|BLUE_EXPRESS",
								message = "solo se admite CHILEXPRESS, STARKEN, CORREOS_CHILE o BLUE_EXPRESS") @Nullable String carrier,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, minLength = 4, maxLength = 40,
				pattern = TrackingNumber.PATTERN,
				description = "Número de guía corregido. Se recorta antes de validar.") @NotBlank(
						message = "el número de guía es obligatorio") @Pattern(regexp = TrackingNumber.PATTERN,
								message = "la guía debe tener entre 4 y 40 letras, números o guiones") @Nullable String trackingNumber) {

	public ShipmentCorrectionRequest {
		trackingNumber = trackingNumber == null ? null : trackingNumber.trim();
	}

}
