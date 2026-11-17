package com.mangateca.api.order.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.mangateca.api.order.domain.CancellationReason;
import com.mangateca.api.order.domain.OrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

/**
 * Detalle de una orden para el administrador: el de {@link OrderDetailResponse} más el cliente y su total de pedidos
 * (punto 11). {@code cancellationReason} y {@code refund} se publican como {@code null}, nunca ausentes.
 */
@Schema(name = "AdminOrderDetailResponse")
public record AdminOrderDetailResponse(UUID id, Instant createdAt, OrderStatus status,
		@Schema(nullable = true) @JsonInclude(JsonInclude.Include.ALWAYS) @Nullable CancellationReason cancellationReason,
		@Schema(minimum = "1") long productsSubtotal,
		@Schema(minimum = "0", description = "Fijado al crear la orden; 0 en órdenes anteriores a 1.1.0.") long shippingCost,
		@Schema(minimum = "1",
				description = "productsSubtotal + shippingCost; monto cobrado y reembolsado. Desde 1.1.0 incluye el envío.") long total,
		int totalQuantity, Instant paymentDeadline, ShippingAddressResponse shippingAddress,
		@Schema(description = "En el orden del carrito.") List<OrderLineResponse> lines,
		@Schema(description = "Del primer cambio (creación) al último, con autor y nota.") List<AdminStatusChangeResponse> statusHistory,
		@Schema(description = "Del más antiguo al más reciente.") List<PaymentAttemptResponse> paymentAttempts,
		@Schema(nullable = true, description = "Siempre presente; null si la orden no tiene reembolso.") @JsonInclude(JsonInclude.Include.ALWAYS) @Nullable RefundResponse refund,
		@Schema(nullable = true, description = "Solo en órdenes SHIPPED o DELIVERED despachadas desde 1.1.0; null en otro caso.") @JsonInclude(JsonInclude.Include.ALWAYS) @Nullable ShipmentResponse shipment,
		@Schema(description = "De la más antigua a la más reciente; vacía si no hubo correcciones.") List<ShipmentCorrectionResponse> shipmentCorrections,
		UUID customerId, String customerName, @Schema(format = "email") String customerEmail,
		long customerOrderCount) {
}
