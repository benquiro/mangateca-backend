package com.mangateca.api.order.application;

import com.mangateca.api.order.domain.Order;
import com.mangateca.api.order.domain.OrderStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Resumen de una orden para los listados (data-model §8). Lleva siempre el cliente: la respuesta del cliente lo omite y
 * la de administración lo incluye.
 */
public record OrderSummary(UUID id, Instant createdAt, OrderStatus status, BigDecimal productsSubtotal,
		BigDecimal shippingCost, BigDecimal total, int totalQuantity, UUID customerId, String customerEmail) {

	public static OrderSummary of(Order order) {
		return new OrderSummary(order.getId(), order.getCreatedAt(), order.getStatus(), order.getProductsSubtotal(),
				order.getShippingCost(), order.getTotal(), order.getTotalQuantity(), order.getCustomerId(),
				order.getCustomerEmail());
	}

}
