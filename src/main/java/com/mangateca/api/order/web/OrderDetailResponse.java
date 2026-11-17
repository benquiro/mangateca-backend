package com.mangateca.api.order.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.mangateca.api.order.domain.CancellationReason;
import com.mangateca.api.order.domain.OrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Detalle de la orden para su cliente. {@code cancellationReason} y {@code refund} se publican como {@code null}, nunca ausentes. */
@Schema(name = "OrderDetailResponse")
public record OrderDetailResponse(UUID id, Instant createdAt, OrderStatus status,
		@Schema(nullable = true) @JsonInclude(JsonInclude.Include.ALWAYS) @Nullable CancellationReason cancellationReason,
		@Schema(minimum = "1") long productsSubtotal,
		@Schema(minimum = "0", description = "Fijado al crear la orden; 0 en órdenes anteriores a 1.1.0.") long shippingCost,
		@Schema(minimum = "1",
				description = "productsSubtotal + shippingCost; monto cobrado y reembolsado. Desde 1.1.0 incluye el envío.") long total,
		int totalQuantity, Instant paymentDeadline, ShippingAddressResponse shippingAddress,
		@Schema(description = "En el orden del carrito.") List<OrderLineResponse> lines,
		@Schema(description = "Del primer cambio (creación) al último.") List<StatusChangeResponse> statusHistory,
		@Schema(description = "Del más antiguo al más reciente.") List<PaymentAttemptResponse> paymentAttempts,
		@Schema(nullable = true, description = "Siempre presente; null si la orden no tiene reembolso.") @JsonInclude(JsonInclude.Include.ALWAYS) @Nullable RefundResponse refund,
		@Schema(nullable = true, description = "Solo en órdenes SHIPPED o DELIVERED despachadas desde 1.1.0; null en otro caso.") @JsonInclude(JsonInclude.Include.ALWAYS) @Nullable ShipmentResponse shipment,
		@Schema(description = "Solicitudes de devolución de la orden, de la más antigua a la más reciente (feature 034); vacía si no hay.") List<ReturnRequestResponse> returnRequests) {
}
