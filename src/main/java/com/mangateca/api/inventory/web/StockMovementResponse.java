package com.mangateca.api.inventory.web;

import com.mangateca.api.inventory.domain.AdjustmentReason;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Movimiento de stock. Sin {@code stockVersion} ni {@code productId} (research R7). */
public record StockMovementResponse(UUID id, int delta, int quantityAfter, AdjustmentReason reason,
		@Schema(nullable = true) @Nullable String note, UUID adminId,
		@Schema(format = "email", description = "Correo del administrador al momento del ajuste.") String adminEmail,
		Instant createdAt) {
}
