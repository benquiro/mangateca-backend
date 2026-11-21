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
		Instant createdAt, @Nullable Instant decidedAt, @Nullable Instant receivedAt, @Nullable Instant refundedAt,
		@Nullable Customer customer, @Nullable Instant deliveredAt, @Nullable String decidedBy) {

	public ReturnRequestView {
		lines = List.copyOf(lines);
	}

	public ReturnRequestView(UUID id, UUID orderId, ReturnStatus status, ReturnReason reason, @Nullable String comment,
			@Nullable String adminComment, List<Line> lines, Money refundAmount, Instant createdAt,
			@Nullable Instant decidedAt, @Nullable Instant receivedAt, @Nullable Instant refundedAt) {
		this(id, orderId, status, reason, comment, adminComment, lines, refundAmount, createdAt, decidedAt, receivedAt,
				refundedAt, null, null, null);
	}

	/** Cliente propietario de la orden devuelta (punto 12). */
	public record Customer(UUID id, String name, String email) {
	}

	/** Línea devuelta: unidades, con el título y el precio de la línea de la orden. */
	public record Line(UUID orderLineId, UUID productId, String title, int quantity, Money unitPrice,
			@Nullable String coverUrl) {

		public Line(UUID orderLineId, UUID productId, String title, int quantity, Money unitPrice) {
			this(orderLineId, productId, title, quantity, unitPrice, null);
		}
	}

	/** Misma vista con la portada actual de cada producto; un producto que ya no existe queda sin portada. */
	public ReturnRequestView withCoverUrls(Map<UUID, String> coverUrls) {
		List<Line> covered = lines.stream()
			.map(line -> new Line(line.orderLineId(), line.productId(), line.title(), line.quantity(),
					line.unitPrice(), coverUrls.get(line.productId())))
			.toList();
		return new ReturnRequestView(id, orderId, status, reason, comment, adminComment, covered, refundAmount,
				createdAt, decidedAt, receivedAt, refundedAt, customer, deliveredAt, decidedBy);
	}

	/** Vista de {@code request}; sus líneas se ordenan como en la orden. */
	public static ReturnRequestView of(ReturnRequest request, Map<UUID, OrderLine> orderLines) {
		return of(request, orderLines, null, null);
	}

	/** Vista de {@code request} enriquecida con cliente y fecha de entrega de la orden. */
	public static ReturnRequestView of(ReturnRequest request, Map<UUID, OrderLine> orderLines,
			@Nullable Customer customer, @Nullable Instant deliveredAt) {
		return of(request, orderLines, customer, deliveredAt, true);
	}

	/** Vista de {@code request} enriquecida con opción de ocultar el correo del administrador que decidió. */
	public static ReturnRequestView of(ReturnRequest request, Map<UUID, OrderLine> orderLines,
			@Nullable Customer customer, @Nullable Instant deliveredAt, boolean includeAdminActor) {
		List<Line> lines = request.getLines()
			.stream()
			.map(line -> line(line, orderLines))
			.sorted(Comparator.comparingInt(line -> orderLines.get(line.orderLineId()).getPosition()))
			.toList();
		return new ReturnRequestView(request.getId(), request.getOrderId(), request.getStatus(), request.getReason(),
				request.getCustomerComment(), request.getAdminComment(), lines, request.getRefundAmount(),
				request.getCreatedAt(), request.getDecidedAt(), request.getReceivedAt(), request.getRefundedAt(),
				customer, deliveredAt, includeAdminActor ? request.getDecidedBy() : null);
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
