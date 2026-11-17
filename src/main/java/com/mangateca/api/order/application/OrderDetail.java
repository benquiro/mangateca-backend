package com.mangateca.api.order.application;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mangateca.api.catalog.Money;
import com.mangateca.api.order.application.returns.ReturnRequestView;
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
import com.mangateca.api.order.domain.ShipmentCorrection;
import com.mangateca.api.order.domain.ShippingAddress;
import org.jspecify.annotations.Nullable;

/**
 * Detalle de una orden (data-model §8 de la 007 y §5 de la 008): resumen, dirección, líneas congeladas, historial de
 * estados con autor y nota, intentos de pago y reembolso, si existe.
 */
public record OrderDetail(OrderSummary summary, @Nullable CancellationReason cancellationReason,
		Instant paymentDeadline, ShippingAddress shippingAddress, List<Line> lines, List<StatusChange> statusHistory,
		List<Attempt> paymentAttempts, @Nullable RefundView refund, @Nullable ShipmentView shipment,
		List<CorrectionView> shipmentCorrections, List<ReturnRequestView> returnRequests, long customerOrderCount) {

	public OrderDetail {
		lines = List.copyOf(lines);
		statusHistory = List.copyOf(statusHistory);
		paymentAttempts = List.copyOf(paymentAttempts);
		shipmentCorrections = List.copyOf(shipmentCorrections);
		returnRequests = List.copyOf(returnRequests);
	}

	public OrderDetail(OrderSummary summary, @Nullable CancellationReason cancellationReason, Instant paymentDeadline,
			ShippingAddress shippingAddress, List<Line> lines, List<StatusChange> statusHistory,
			List<Attempt> paymentAttempts, @Nullable RefundView refund, @Nullable ShipmentView shipment,
			List<CorrectionView> shipmentCorrections, List<ReturnRequestView> returnRequests) {
		this(summary, cancellationReason, paymentDeadline, shippingAddress, lines, statusHistory, paymentAttempts,
				refund, shipment, shipmentCorrections, returnRequests, 0L);
	}

	/** Detalle sin solicitudes de devolución cargadas (todo lo que no es la lectura del cliente). */
	public OrderDetail(OrderSummary summary, @Nullable CancellationReason cancellationReason, Instant paymentDeadline,
			ShippingAddress shippingAddress, List<Line> lines, List<StatusChange> statusHistory,
			List<Attempt> paymentAttempts, @Nullable RefundView refund, @Nullable ShipmentView shipment,
			List<CorrectionView> shipmentCorrections) {
		this(summary, cancellationReason, paymentDeadline, shippingAddress, lines, statusHistory, paymentAttempts,
				refund, shipment, shipmentCorrections, List.of(), 0L);
	}

	/** Mismo detalle con las solicitudes de devolución de la orden, de la más antigua a la más reciente (feature 034). */
	public OrderDetail withReturnRequests(List<ReturnRequestView> returnRequests) {
		return new OrderDetail(summary, cancellationReason, paymentDeadline, shippingAddress, lines, statusHistory,
				paymentAttempts, refund, shipment, shipmentCorrections, returnRequests, customerOrderCount);
	}

	/** Mismo detalle con el nombre de cuenta y el recuento total de pedidos del cliente (punto 11). */
	public OrderDetail withCustomerMetadata(String customerName, long customerOrderCount) {
		return new OrderDetail(summary.withCustomerName(customerName), cancellationReason, paymentDeadline,
				shippingAddress, lines, statusHistory, paymentAttempts, refund, shipment, shipmentCorrections,
				returnRequests, customerOrderCount);
	}

	/**
	 * Detalle del agregado para cliente o mutaciones sin cargar correcciones. Recorre sus colecciones perezosas dentro
	 * de una transacción (4 consultas fijas por {@code order_id}, sin tocar {@code shipment_corrections}).
	 */
	public static OrderDetail of(Order order) {
		return build(order, List.of());
	}

	/**
	 * Detalle administrativo incluyendo el historial de correcciones de despacho (1 consulta extra por
	 * {@code shipment_corrections}, FR-023, R13).
	 */
	public static OrderDetail ofWithCorrections(Order order) {
		return build(order, order.getShipmentCorrections().stream().map(CorrectionView::of).toList());
	}

	private static OrderDetail build(Order order, List<CorrectionView> corrections) {
		@Nullable Shipment shipment = order.getShipment();
		return new OrderDetail(OrderSummary.of(order), order.getCancellationReason(), order.getPaymentDeadline(),
				order.getShippingAddress(), order.getLines().stream().map(Line::of).toList(),
				order.getStatusHistory().stream().map(StatusChange::of).toList(),
				order.getPaymentAttempts().stream()
			.filter(a -> a.getResult() != PaymentAttemptResult.REQUESTED)
			.map(Attempt::of)
			.toList(),
				order.getRefund().map(RefundView::of).orElse(null),
				shipment == null ? null : ShipmentView.of(shipment), corrections);
	}

	/** Mismo detalle con la portada actual de cada producto; un producto que ya no existe queda sin portada. */
	public OrderDetail withCoverUrls(Map<UUID, String> coverUrls) {
		return new OrderDetail(summary, cancellationReason, paymentDeadline, shippingAddress,
				lines.stream().map(line -> line.withCoverUrl(coverUrls.get(line.productId()))).toList(), statusHistory,
				paymentAttempts, refund, shipment, shipmentCorrections, returnRequests, customerOrderCount);
	}

	/** {@code coverUrl} es la portada actual del producto, no un dato congelado: {@code null} si ya no existe. */
	public record Line(UUID id, UUID productId, String title, Money unitPrice, int quantity, Money subtotal,
			@Nullable String coverUrl) {

		public Line(UUID id, UUID productId, String title, Money unitPrice, int quantity, Money subtotal) {
			this(id, productId, title, unitPrice, quantity, subtotal, null);
		}

		static Line of(OrderLine line) {
			return new Line(line.getId(), line.getProductId(), line.getTitle(), line.getUnitPrice(), line.getQuantity(),
					line.getSubtotal());
		}

		Line withCoverUrl(@Nullable String coverUrl) {
			return new Line(id, productId, title, unitPrice, quantity, subtotal, coverUrl);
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
	public record RefundView(Money amount, String gatewayReference, String paymentGatewayReference,
			RefundReason reason, Instant refundedAt) {

		static RefundView of(Refund refund) {
			return new RefundView(refund.getAmount(), refund.getGatewayReference(),
					refund.getPaymentAttempt().getGatewayReference(), refund.getReason(), refund.getRefundedAt());
		}

	}

	public record Attempt(PaymentAttemptResult result, Money amount, String gatewayReference,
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

	/** Corrección del despacho (solo administración, feature 029). */
	public record CorrectionView(UUID adminId, String adminEmail, Instant correctedAt,
			@Nullable Carrier previousCarrier, @Nullable String previousTrackingNumber, Carrier carrier,
			String trackingNumber) {

		static CorrectionView of(ShipmentCorrection correction) {
			return new CorrectionView(correction.getAdminId(), correction.getAdminEmail(), correction.getCorrectedAt(),
					correction.getPreviousCarrier(), correction.getPreviousTrackingNumber(), correction.getCarrier(),
					correction.getTrackingNumber());
		}

	}

}
