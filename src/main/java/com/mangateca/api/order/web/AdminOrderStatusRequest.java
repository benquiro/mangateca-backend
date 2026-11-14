package com.mangateca.api.order.web;

import com.mangateca.api.order.domain.TrackingNumber;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/**
 * Cuerpo de {@code PUT /api/v1/admin/orders/{orderId}/status}. {@code status} y {@code expectedStatus} son
 * {@code String} para que un valor desconocido también responda 400 con el campo (research R9 de la 007). {@code note} y
 * {@code trackingNumber} se recortan antes de validar; {@code SHIPPED} exige {@code carrier} y {@code trackingNumber},
 * mientras {@code CANCELLED} exige {@code note} y {@code expectedStatus} ({@link ValidAdminStatusChange}).
 */
@Schema(name = "AdminOrderStatusRequest")
@ValidAdminStatusChange
public record AdminOrderStatusRequest(@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
		allowableValues = { "SHIPPED", "DELIVERED", "CANCELLED" },
		description = "SHIPPED (desde PAID), DELIVERED (desde SHIPPED) o CANCELLED (desde PENDING_PAYMENT o PAID).")
@NotNull @Pattern(regexp = "SHIPPED|DELIVERED|CANCELLED",
		message = "solo se admite SHIPPED, DELIVERED o CANCELLED") @Nullable String status,
		@Schema(allowableValues = { "PENDING_PAYMENT", "PAID" },
				description = "Obligatorio con CANCELLED: el estado que el administrador vio. Si no es el vigente => 409 `order-status-conflict`.") @Pattern(
						regexp = "PENDING_PAYMENT|PAID",
						message = "solo se admite PENDING_PAYMENT o PAID") @Nullable String expectedStatus,
		@Schema(minLength = 1, maxLength = 500,
				description = "Se recorta antes de validar. Obligatoria con CANCELLED; opcional con SHIPPED/DELIVERED. En blanco o de más de 500 caracteres => 400 en `note`. Visible para el cliente dueño.") @Size(
						min = 1, max = 500,
						message = "la nota debe tener entre 1 y 500 caracteres") @Nullable String note,
		@Schema(allowableValues = { "CHILEXPRESS", "STARKEN", "CORREOS_CHILE", "BLUE_EXPRESS" },
				description = "Obligatorio con SHIPPED; con DELIVERED o CANCELLED => 400.") @Pattern(
						regexp = "CHILEXPRESS|STARKEN|CORREOS_CHILE|BLUE_EXPRESS",
						message = "solo se admite CHILEXPRESS, STARKEN, CORREOS_CHILE o BLUE_EXPRESS") @Nullable String carrier,
		@Schema(pattern = TrackingNumber.PATTERN,
				description = "Se recorta antes de validar. Obligatorio con SHIPPED; con DELIVERED o CANCELLED => 400.") @Pattern(
						regexp = TrackingNumber.PATTERN,
						message = "la guía debe tener entre 4 y 40 letras, números o guiones") @Nullable String trackingNumber) {

	public static final String SHIPPED = "SHIPPED";

	public static final String DELIVERED = "DELIVERED";

	public static final String CANCELLED = "CANCELLED";

	public AdminOrderStatusRequest {
		note = note == null ? null : note.strip();
		trackingNumber = trackingNumber == null ? null : trackingNumber.strip();
	}

}
