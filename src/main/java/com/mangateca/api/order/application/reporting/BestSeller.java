package com.mangateca.api.order.application.reporting;

import com.mangateca.api.catalog.Money;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Producto del ranking con sus unidades y monto vendidos en el rango. */
public record BestSeller(UUID productId, String title, long units, Money amount, @Nullable String coverUrl) {

	public BestSeller {
		if (title.isBlank()) {
			throw new IllegalArgumentException("el título no puede estar vacío");
		}
		if (units < 1 || amount == null || !amount.isPositive()) {
			throw new IllegalArgumentException("un producto vendido tiene al menos una unidad y un monto positivo");
		}
	}

}
