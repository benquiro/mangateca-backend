package com.mangateca.api.inventory.domain;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

/** Filas de stock reales para tests fuera del paquete de dominio ({@code StockLevel.initial} no es público). */
public final class StockLevelFixtures {

	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-03-01T12:00:00Z"), ZoneOffset.UTC);

	private StockLevelFixtures() {
	}

	/** Stock con la cantidad dada, obtenida con un ajuste de reposición real. */
	public static StockLevel withQuantity(UUID productId, int quantity) {
		StockLevel stock = StockLevel.initial(productId, CLOCK.instant());
		if (quantity > 0) {
			stock.adjust(AdjustmentReason.RESTOCK, quantity, null, new AdminRef(UUID.randomUUID(), "admin@example.com"),
					CLOCK);
		}
		return stock;
	}

}
