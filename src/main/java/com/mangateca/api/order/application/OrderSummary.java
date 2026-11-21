package com.mangateca.api.order.application;

import java.time.Instant;
import java.util.UUID;

import com.mangateca.api.catalog.Money;
import com.mangateca.api.order.domain.CancellationReason;
import com.mangateca.api.order.domain.Order;
import com.mangateca.api.order.domain.OrderStatus;
import org.jspecify.annotations.Nullable;

/**
 * Resumen de una orden para los listados (data-model §8). Lleva siempre el cliente: la respuesta del cliente lo omite y
 * la de administración lo incluye.
 */
public record OrderSummary(UUID id, Instant createdAt, OrderStatus status, Money productsSubtotal,
		Money shippingCost, Money total, int totalQuantity, UUID customerId, String customerEmail,
		@Nullable CancellationReason cancellationReason, String customerName, Instant paymentDeadline) {

	public OrderSummary(UUID id, Instant createdAt, OrderStatus status, Money productsSubtotal, Money shippingCost,
			Money total, int totalQuantity, UUID customerId, String customerEmail) {
		this(id, createdAt, status, productsSubtotal, shippingCost, total, totalQuantity, customerId, customerEmail,
				null, customerEmail, createdAt);
	}

	public static OrderSummary of(Order order) {
		return of(order, order.getShippingAddress().recipient());
	}

	public static OrderSummary of(Order order, String customerName) {
		return new OrderSummary(order.getId(), order.getCreatedAt(), order.getStatus(), order.getProductsSubtotal(),
				order.getShippingCost(), order.getTotal(), order.getTotalQuantity(), order.getCustomerId(),
				order.getCustomerEmail(), order.getCancellationReason(), customerName, order.getPaymentDeadline());
	}

	public OrderSummary withCustomerName(String name) {
		return new OrderSummary(id, createdAt, status, productsSubtotal, shippingCost, total, totalQuantity, customerId,
				customerEmail, cancellationReason, name, paymentDeadline);
	}

}
