package com.mangateca.api.inventory;

import java.util.Set;
import java.util.UUID;

/**
 * API pública del módulo {@code inventory}, consumida por {@code order}: resultado de reservar el stock de una orden.
 * {@link Shortage} no expone cantidades; solo qué productos no alcanzan (FR-002).
 */
public sealed interface ReservationResult permits ReservationResult.Reserved, ReservationResult.Shortage {

	/** Todas las unidades quedaron apartadas. */
	record Reserved() implements ReservationResult {
	}

	/**
	 * Ninguna unidad se apartó: {@code outOfStock} son los productos sin stock y {@code insufficient} los que tienen
	 * menos unidades que las pedidas.
	 */
	record Shortage(Set<UUID> outOfStock, Set<UUID> insufficient) implements ReservationResult {

		public Shortage {
			outOfStock = Set.copyOf(outOfStock);
			insufficient = Set.copyOf(insufficient);
		}

	}

}
