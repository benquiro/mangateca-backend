package com.mangateca.api.cart.domain;

import com.mangateca.api.catalog.ProductStatus;
import org.jspecify.annotations.Nullable;

/** Estado derivado de una línea del carrito (FR-009); nunca se almacena. */
public enum CartLineStatus {

	/** Publicado y con stock suficiente para la cantidad de la línea. */
	AVAILABLE,

	/** Publicado, con stock mayor que 0 pero menor que la cantidad de la línea. */
	INSUFFICIENT_STOCK,

	/** Publicado y sin stock. */
	OUT_OF_STOCK,

	/** No publicado o inexistente. */
	UNAVAILABLE;

	/**
	 * Estado de una línea según la publicación del producto ({@code null} si no existe), su stock y la cantidad de la
	 * línea.
	 */
	public static CartLineStatus of(@Nullable ProductStatus status, int stock, int quantity) {
		if (status != ProductStatus.PUBLISHED) {
			return UNAVAILABLE;
		}
		if (stock <= 0) {
			return OUT_OF_STOCK;
		}
		return stock < quantity ? INSUFFICIENT_STOCK : AVAILABLE;
	}

	/** Solo las líneas disponibles suman al total y a las unidades (FR-010). */
	public boolean countsTowardsTotal() {
		return this == AVAILABLE;
	}

	/** Las líneas no disponibles no muestran precio ni subtotal (FR-010). */
	public boolean showsPrice() {
		return this != UNAVAILABLE;
	}

}
