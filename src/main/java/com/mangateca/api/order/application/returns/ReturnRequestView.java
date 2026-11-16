package com.mangateca.api.order.application.returns;

import com.mangateca.api.catalog.Money;
import com.mangateca.api.order.domain.OrderLine;
import com.mangateca.api.order.domain.ReturnReason;
import com.mangateca.api.order.domain.ReturnRequest;
import com.mangateca.api.order.domain.ReturnRequestLine;
import com.mangateca.api.order.domain.ReturnStatus;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Solicitud de devolución con sus líneas ya resueltas (título y precio congelados en la orden). */
public record ReturnRequestView(UUID id, UUID orderId, ReturnStatus status, ReturnReason reason,
		@Nullable String comment, @Nullable String adminComment, List<Line> lines, Money refundAmount,
		Instant createdAt, @Nullable Instant decidedAt, @Nullable Instant receivedAt, @Nullable Instant refundedAt) {

	public ReturnRequestView {
		lines = List.copyOf(lines);
	}

	/** Línea devuelta: unidades, con el título y el precio de la línea de la orden. */
	public record Line(UUID orderLineId, UUID productId, String title, int quantity, Money unitPrice) {
	}

	/** Vista de {@code request}; sus líneas se ordenan como en la orden. */
	public static ReturnRequestView of(ReturnRequest request, Map<UUID, OrderLine> orderLines) {
		List<Line> lines = request.getLines()
			.stream()
			.map(line -> line(line, orderLines))
			.sorted(Comparator.comparingInt(line -> orderLines.get(line.orderLineId()).getPosition()))
			.toList();
		return new ReturnRequestView(request.getId(), request.getOrderId(), request.getStatus(), request.getReason(),
				request.getCustomerComment(), request.getAdminComment(), lines, request.getRefundAmount(),
				request.getCreatedAt(), request.getDecidedAt(), request.getReceivedAt(), request.getRefundedAt());
	}

	private static Line line(ReturnRequestLine line, Map<UUID, OrderLine> orderLines) {
		OrderLine orderLine = orderLines.get(line.getOrderLineId());
		if (orderLine == null) {
			throw new IllegalStateException("la línea de la devolución no existe en la orden");
		}
		return new Line(orderLine.getId(), orderLine.getProductId(), orderLine.getTitle(), line.getQuantity(),
				orderLine.getUnitPrice());
	}

}
