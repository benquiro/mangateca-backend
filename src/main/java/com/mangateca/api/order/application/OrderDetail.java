package com.mangateca.api.order.application;

import com.mangateca.api.order.domain.CancellationReason;
import com.mangateca.api.order.domain.Carrier;
import com.mangateca.api.order.domain.Order;
import com.mangateca.api.order.domain.OrderLine;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.domain.OrderStatusChange;
import com.mangateca.api.order.domain.PaymentAttempt;
import com.mangateca.api.order.domain.PaymentAttemptResult;
import com.mangateca.api.order.domain.Refund;
import com.mangateca.api.order.domain.RefundReason;
import com.mangateca.api.order.domain.Shipment;
import com.mangateca.api.order.domain.ShippingAddress;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Detalle de una orden (data-model §8 de la 007 y §5 de la 008): resumen, dirección, líneas congeladas, historial de
 * estados con autor y nota, intentos de pago y reembolso, si existe.
 */
public record OrderDetail(OrderSummary summary, @Nullable CancellationReason cancellationReason,
		Instant paymentDeadline, ShippingAddress shippingAddress, List<Line> lines, List<StatusChange> statusHistory,
		List<Attempt> paymentAttempts, @Nullable RefundView refund, @Nullable ShipmentView shipment) {

	public OrderDetail {
		lines = List.copyOf(lines);
		statusHistory = List.copyOf(statusHistory);
		paymentAttempts = List.copyOf(paymentAttempts);
	}

	/**
	 * Detalle del agregado. Recorre sus colecciones perezosas: debe llamarse dentro de una transacción (4 consultas fijas
	 * por {@code order_id}, research R12 de la 007 y R5 de la 008; el intento reembolsado ya está entre los intentos).
	 */
	public static OrderDetail of(Order order) {
		@Nullable Shipment shipment = order.getShipment();
		return new OrderDetail(OrderSummary.of(order), order.getCancellationReason(), order.getPaymentDeadline(),
				order.getShippingAddress(), order.getLines().stream().map(Line::of).toList(),
				order.getStatusHistory().stream().map(StatusChange::of).toList(),
				order.getPaymentAttempts().stream().map(Attempt::of).toList(),
				order.getRefund().map(RefundView::of).orElse(null),
				shipment == null ? null : ShipmentView.of(shipment));
	}

	public record Line(UUID productId, String title, BigDecimal unitPrice, int quantity, BigDecimal subtotal) {

		static Line of(OrderLine line) {
			return new Line(line.getProductId(), line.getTitle(), line.getUnitPrice(), line.getQuantity(),
					line.getSubtotal());
		}

	}

	/** {@code note} y {@code adminEmail} solo en los cambios de un administrador. */
	public record StatusChange(OrderStatus status, @Nullable CancellationReason cancellationReason,
			Instant changedAt, @Nullable String note, @Nullable String adminEmail) {

		static StatusChange of(OrderStatusChange change) {
			return new StatusChange(change.getStatus(), change.getCancellationReason(), change.getChangedAt(),
					change.getNote(), change.getAdminEmail());
		}

	}

	/** Reembolso por el total; {@code paymentGatewayReference} es la referencia del pago aprobado reembolsado. */
	public record RefundView(BigDecimal amount, String gatewayReference, String paymentGatewayReference,
			RefundReason reason, Instant refundedAt) {

		static RefundView of(Refund refund) {
			return new RefundView(refund.getAmount(), refund.getGatewayReference(),
					refund.getPaymentAttempt().getGatewayReference(), refund.getReason(), refund.getRefundedAt());
		}

	}

	public record Attempt(PaymentAttemptResult result, BigDecimal amount, String gatewayReference,
			Instant attemptedAt) {

		static Attempt of(PaymentAttempt attempt) {
			return new Attempt(attempt.getResult(), attempt.getAmount(), attempt.getGatewayReference(),
					attempt.getAttemptedAt());
		}

	}

	/** Datos de despacho cuando la orden fue enviada con transportista y guía (feature 029). */
	public record ShipmentView(Carrier carrier, String carrierName, String trackingNumber, Instant shippedAt,
			String trackingUrl) {

		static ShipmentView of(Shipment shipment) {
			return new ShipmentView(shipment.getCarrier(), shipment.getCarrier().displayName(),
					shipment.getTrackingNumber(), shipment.getShippedAt(), shipment.trackingUrl());
		}

	}

}
