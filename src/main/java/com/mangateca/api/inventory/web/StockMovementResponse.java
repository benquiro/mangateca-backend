package com.mangateca.api.inventory.web;

import com.mangateca.api.inventory.domain.MovementReason;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Movimiento de stock. Sin {@code stockVersion} ni {@code productId} (research R7). Los movimientos {@code ORDER},
 * {@code RELEASE} y {@code RETURN} no tienen administrador y sí orden (cambio aditivo de la 007, FR-027).
 */
public record StockMovementResponse(UUID id, int delta, int quantityAfter, MovementReason reason,
		@Schema(nullable = true) @Nullable String note,
		@Schema(nullable = true, description = "null en movimientos ORDER, RELEASE y RETURN.") @Nullable UUID adminId,
		@Schema(nullable = true, format = "email",
				description = "Correo del administrador al momento del ajuste; null en movimientos ORDER, RELEASE y RETURN.") @Nullable String adminEmail,
		@Schema(nullable = true,
				description = "Orden que causó el movimiento; null en ajustes del administrador.") @Nullable UUID orderId,
		Instant createdAt) {
}
