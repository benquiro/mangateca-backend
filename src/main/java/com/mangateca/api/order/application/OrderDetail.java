package com.mangateca.api.order.application;

import com.mangateca.api.order.domain.CancellationReason;
import com.mangateca.api.order.domain.Order;
import com.mangateca.api.order.domain.OrderLine;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.domain.OrderStatusChange;
import com.mangateca.api.order.domain.PaymentAttempt;
import com.mangateca.api.order.domain.PaymentAttemptResult;
import com.mangateca.api.order.domain.ShippingAddress;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Detalle de una orden (data-model §8): resumen, dirección, líneas congeladas, historial de estados e intentos de pago.
 */
public record OrderDetail(OrderSummary summary, @Nullable CancellationReason cancellationReason,
		Instant paymentDeadline, ShippingAddress shippingAddress, List<Line> lines, List<StatusChange> statusHistory,
		List<Attempt> paymentAttempts) {

	public OrderDetail {
		lines = List.copyOf(lines);
		statusHistory = List.copyOf(statusHistory);
		paymentAttempts = List.copyOf(paymentAttempts);
	}

	/**
	 * Detalle del agregado. Recorre sus colecciones perezosas: debe llamarse dentro de una transacción (3 consultas fijas
	 * por {@code order_id}, research R12).
	 */
	public static OrderDetail of(Order order) {
		return new OrderDetail(OrderSummary.of(order), order.getCancellationReason(), order.getPaymentDeadline(),
				order.getShippingAddress(), order.getLines().stream().map(Line::of).toList(),
				order.getStatusHistory().stream().map(StatusChange::of).toList(),
				order.getPaymentAttempts().stream().map(Attempt::of).toList());
	}

	public record Line(UUID productId, String title, BigDecimal unitPrice, int quantity, BigDecimal subtotal) {

		static Line of(OrderLine line) {
			return new Line(line.getProductId(), line.getTitle(), line.getUnitPrice(), line.getQuantity(),
					line.getSubtotal());
		}

	}

	public record StatusChange(OrderStatus status, @Nullable CancellationReason cancellationReason,
			Instant changedAt) {

		static StatusChange of(OrderStatusChange change) {
			return new StatusChange(change.getStatus(), change.getCancellationReason(), change.getChangedAt());
		}

	}

	public record Attempt(PaymentAttemptResult result, BigDecimal amount, String gatewayReference,
			Instant attemptedAt) {

		static Attempt of(PaymentAttempt attempt) {
			return new Attempt(attempt.getResult(), attempt.getAmount(), attempt.getGatewayReference(),
					attempt.getAttemptedAt());
		}

	}

}
