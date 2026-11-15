package com.mangateca.api.order.application.checkout;

import com.mangateca.api.catalog.Money;
import com.mangateca.api.order.domain.ShippingAddress;
import java.util.Objects;
import java.util.UUID;

/**
 * Crear la orden desde el carrito del cliente: {@code expectedTotal} es el total que vio (CLP), y la dirección ya está
 * normalizada.
 */
public record PlaceOrderCommand(UUID customerId, String customerEmail, Money expectedTotal,
		ShippingAddress address) {

	public PlaceOrderCommand {
		Objects.requireNonNull(customerId, "customerId");
		Objects.requireNonNull(customerEmail, "customerEmail");
		Objects.requireNonNull(expectedTotal, "expectedTotal");
		Objects.requireNonNull(address, "address");
	}

}
