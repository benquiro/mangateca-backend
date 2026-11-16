package com.mangateca.api.order.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.mangateca.api.order.domain.ReturnReason;
import com.mangateca.api.order.domain.ReturnStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Solicitud de devolución (feature 034, US11). {@code ACCEPTED} significa «esperando la recepción». El importe es la
 * suma de {@code unitPrice × quantity} de sus líneas, en CLP. Los campos opcionales se publican como {@code null},
 * nunca ausentes.
 */
@Schema(name = "ReturnRequestResponse")
public record ReturnRequestResponse(UUID id, UUID orderId, ReturnStatus status, ReturnReason reason,
		@Schema(nullable = true) @JsonInclude(JsonInclude.Include.ALWAYS) @Nullable String comment,
		@Schema(nullable = true,
				description = "Comentario del administrador; obligatorio al rechazar.") @JsonInclude(JsonInclude.Include.ALWAYS) @Nullable String adminComment,
		@Schema(description = "En el orden de la orden.") List<ReturnRequestLineResponse> lines,
		@Schema(minimum = "1", description = "Suma de unitPrice × quantity de las líneas, en CLP.") long refundAmount,
		Instant createdAt,
		@Schema(nullable = true) @JsonInclude(JsonInclude.Include.ALWAYS) @Nullable Instant decidedAt,
		@Schema(nullable = true) @JsonInclude(JsonInclude.Include.ALWAYS) @Nullable Instant receivedAt,
		@Schema(nullable = true) @JsonInclude(JsonInclude.Include.ALWAYS) @Nullable Instant refundedAt,
		@Schema(nullable = true, description = "Cliente propietario del pedido.") @JsonInclude(JsonInclude.Include.ALWAYS) @Nullable Customer customer,
		@Schema(nullable = true, description = "Instante en que el pedido fue entregado.") @JsonInclude(JsonInclude.Include.ALWAYS) @Nullable Instant deliveredAt,
		@Schema(nullable = true, description = "Correo del administrador que aceptó o rechazó la solicitud.") @JsonInclude(JsonInclude.Include.ALWAYS) @Nullable String decidedBy) {

	public record Customer(UUID id, String name, String email) {
	}

}
