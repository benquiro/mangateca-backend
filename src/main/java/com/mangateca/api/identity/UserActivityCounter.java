package com.mangateca.api.identity;

import java.util.UUID;

/**
 * Puerto de {@code identity}: cuenta la actividad de una cuenta en el módulo que posee el dato (pedidos, reseñas), sin
 * que {@code identity} dependa de ese módulo.
 */
public interface UserActivityCounter {

	Metric metric();

	long countFor(UUID userId);

	/** Actividad que se informa en el detalle administrativo de la cuenta. */
	enum Metric {

		ORDERS, REVIEWS

	}

}
