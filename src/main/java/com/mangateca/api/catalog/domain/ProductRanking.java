package com.mangateca.api.catalog.domain;

/** Órdenes del listado que dependen de la proyección {@code product_metrics} (research R2, R3). */
public enum ProductRanking {

	/** Unidades vendidas en los últimos 30 días, de más a menos. */
	BEST_SELLING,

	/** Valoración media con un decimal, de mejor a peor, con mínimo de 3 reseñas para ir primero. */
	RATING

}
