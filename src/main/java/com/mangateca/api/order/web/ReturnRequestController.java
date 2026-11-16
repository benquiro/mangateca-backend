package com.mangateca.api.order.web;

import com.mangateca.api.order.application.returns.ReturnLineCommand;
import com.mangateca.api.order.application.returns.ReturnRequestService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Solicitudes de devolución del cliente autenticado (feature 034, US11). El cliente sale siempre del {@code sub} del
 * token; el cliente ve sus solicitudes en {@code returnRequests} del detalle de la orden.
 */
@RestController
@RequestMapping("/api/v1/orders/{orderId}/return-requests")
@Tag(name = "Returns",
		description = "Devoluciones de pedidos entregados. El cliente (rol `CUSTOMER`) las pide dentro de los 10 días siguientes a la entrega; el administrador las acepta o rechaza y, al confirmar que recibió el producto, se reembolsa por la pasarela y se repone el stock.")
@SecurityRequirement(name = "bearerAuth", scopes = "CUSTOMER")
public class ReturnRequestController {

	private final ReturnRequestService service;

	private final OrderMapper mapper;

	public ReturnRequestController(ReturnRequestService service, OrderMapper mapper) {
		this.service = service;
		this.mapper = mapper;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(operationId = "createReturnRequest", summary = "Solicitar la devolución de una orden entregada (US11)",
			description = "Registra una solicitud `PENDING` por las unidades indicadas de las líneas de la orden (`orderLineId` es el `id` de cada línea del detalle de la orden). Orden de comprobación: cuerpo (400) -> orden propia (404) -> entregada (409 `order-not-delivered`) -> entregada hace 10 días o menos (409 `return-window-closed`) -> líneas de la orden y cantidad no mayor que la comprada (400) -> unidades no incluidas en una solicitud pendiente, aceptada, reembolsada o con reembolso fallido (409 `return-units-unavailable`). Una solicitud rechazada libera sus unidades.")
	@ApiResponse(responseCode = "201", description = "Solicitud creada en PENDING.")
	@ApiResponse(responseCode = "400", description = "Cuerpo o líneas inválidos",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "La orden no existe o es de otro cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409",
			description = "`order-not-delivered`, `return-window-closed` o `return-units-unavailable`.",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public ReturnRequestResponse create(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID orderId,
			@Valid @RequestBody CreateReturnRequestRequest request) {
		List<ReturnLineCommand> lines = Objects.requireNonNull(request.lines())
			.stream()
			.map(line -> new ReturnLineCommand(Objects.requireNonNull(line.orderLineId()),
					Objects.requireNonNull(line.quantity())))
			.toList();
		return mapper.toResponse(service.create(TokenClaims.subject(jwt), orderId,
				Objects.requireNonNull(request.reason()), request.comment(), lines));
	}

}
