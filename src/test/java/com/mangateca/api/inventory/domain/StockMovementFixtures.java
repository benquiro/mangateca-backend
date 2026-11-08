package com.mangateca.api.inventory.domain;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Movimientos reales creados desde el dominio, para tests fuera de este paquete. */
public final class StockMovementFixtures {

	private StockMovementFixtures() {
	}

	/** Reposición de {@code delta} unidades sobre un stock nuevo del producto (cantidad resultante = delta). */
	public static StockMovement restock(UUID productId, int delta, @Nullable String note, AdminRef by, Instant at) {
		return StockLevel.initial(productId, at)
			.adjust(AdjustmentReason.RESTOCK, delta, note, by, Clock.fixed(at, ZoneOffset.UTC));
	}

}
