package com.mangateca.api.order.web;

import com.mangateca.api.order.domain.OrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Conteos de órdenes pendientes y las que más esperan, de la más antigua a la más reciente. */
@Schema(name = "PendingOrdersReportResponse",
		requiredProperties = { "paidCount", "pendingPaymentCount", "totalCount", "orders" })
public record PendingOrdersReportResponse(long paidCount, long pendingPaymentCount, long totalCount,
		List<Item> orders) {

	/** Orden pendiente; {@code waitingSince} es el pago si está PAID y la creación si está PENDING_PAYMENT. */
	@Schema(name = "PendingOrderItem",
			requiredProperties = { "id", "status", "total", "totalQuantity", "waitingSince" })
	public record Item(UUID id,
			@Schema(allowableValues = { "PENDING_PAYMENT", "PAID" }) OrderStatus status, long total, int totalQuantity, Instant waitingSince) {
	}

}
