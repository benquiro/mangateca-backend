package com.mangateca.api.order.application.checkout;

import java.util.UUID;

/** Línea del carrito que impide crear la orden y por qué (FR-002). Sin cantidades ni stock. */
public record UnpurchasableLine(UUID productId, LineStatus status) {

	public enum LineStatus {

		UNAVAILABLE, OUT_OF_STOCK, INSUFFICIENT_STOCK

	}

}
