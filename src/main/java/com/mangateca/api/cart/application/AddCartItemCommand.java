package com.mangateca.api.cart.application;

import java.util.Objects;
import java.util.UUID;

/** Agregar {@code quantity} unidades de un producto al carrito del cliente autenticado. */
public record AddCartItemCommand(UUID productId, int quantity) {

	public AddCartItemCommand {
		Objects.requireNonNull(productId, "productId");
	}

}
