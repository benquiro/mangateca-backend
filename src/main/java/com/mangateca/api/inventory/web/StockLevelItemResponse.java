package com.mangateca.api.inventory.web;

import com.mangateca.api.catalog.ProductStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Stock de un producto en el listado administrativo. */
public record StockLevelItemResponse(UUID productId, String title, ProductStatus status, int quantity,
		boolean lowStock, long version,
		@Schema(nullable = true, description = "Instante del último movimiento registrado.") @Nullable Instant lastMovementAt,
		String coverUrl) {

}
