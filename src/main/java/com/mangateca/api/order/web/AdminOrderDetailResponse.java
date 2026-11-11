package com.mangateca.api.order.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.mangateca.api.order.domain.CancellationReason;
import com.mangateca.api.order.domain.OrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Detalle de una orden para el administrador: el de {@link OrderDetailResponse} más el cliente.
 * {@code cancellationReason} y {@code refund} se publican como {@code null}, nunca ausentes.
 */
@Schema(name = "AdminOrderDetailResponse")
public record AdminOrderDetailResponse(UUID id, Instant createdAt, OrderStatus status,
		@Schema(nullable = true) @JsonInclude(JsonInclude.Include.ALWAYS) @Nullable CancellationReason cancellationReason,
		long total, int totalQuantity, Instant paymentDeadline, ShippingAddressResponse shippingAddress,
		@Schema(description = "En el orden del carrito.") List<OrderLineResponse> lines,
		@Schema(description = "Del primer cambio (creación) al último, con autor y nota.") List<AdminStatusChangeResponse> statusHistory,
		@Schema(description = "Del más antiguo al más reciente.") List<PaymentAttemptResponse> paymentAttempts,
		@Schema(nullable = true, description = "Siempre presente; null si la orden no tiene reembolso.") @JsonInclude(JsonInclude.Include.ALWAYS) @Nullable RefundResponse refund,
		UUID customerId, @Schema(format = "email") String customerEmail) {
}
