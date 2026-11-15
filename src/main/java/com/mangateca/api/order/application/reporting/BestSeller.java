package com.mangateca.api.order.application.reporting;

import java.math.BigDecimal;
import java.util.UUID;

/** Producto del ranking con sus unidades y monto vendidos en el rango. */
public record BestSeller(UUID productId, String title, long units, BigDecimal amount) {

	public BestSeller {
		if (title.isBlank()) {
			throw new IllegalArgumentException("el título no puede estar vacío");
		}
		if (units < 1 || amount.signum() <= 0) {
			throw new IllegalArgumentException("un producto vendido tiene al menos una unidad y un monto positivo");
		}
	}

}
