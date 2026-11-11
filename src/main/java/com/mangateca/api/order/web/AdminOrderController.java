package com.mangateca.api.order.web;

import com.mangateca.api.order.application.AdminOrderService;
import com.mangateca.api.order.domain.OrderStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Órdenes de todos los clientes para el administrador (US6). Rol ADMIN por URL y por {@code @PreAuthorize}. */
@RestController
@RequestMapping("/api/v1/admin/orders")
@Tag(name = "Admin Orders")
public class AdminOrderController {

	private final AdminOrderService adminOrderService;

	private final OrderMapper mapper;

	public AdminOrderController(AdminOrderService adminOrderService, OrderMapper mapper) {
		this.adminOrderService = adminOrderService;
		this.mapper = mapper;
	}

	@GetMapping
	@Operation(operationId = "adminListOrders", summary = "Listar todas las órdenes (US6)",
			description = "Órdenes de todos los clientes, de la más reciente a la más antigua, con filtro opcional por estado.")
	@ApiResponse(responseCode = "200", description = "Órdenes de todos los clientes, de la más reciente a la más antigua.")
	@ApiResponse(responseCode = "400", description = "Estado o paginación inválidos",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es administrador",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public PageResponse<AdminOrderSummaryResponse> list(@RequestParam(required = false) @Nullable OrderStatus status,
			@Valid @ModelAttribute PageParams pageParams) {
		return PageResponse.from(adminOrderService.list(status, pageParams.page(), pageParams.size())
			.map(mapper::toAdminResponse));
	}

	@GetMapping("/{orderId}")
	@Operation(operationId = "adminGetOrder", summary = "Detalle de cualquier orden (US6)")
	@ApiResponse(responseCode = "200", description = "Detalle con el cliente.")
	@ApiResponse(responseCode = "400", description = "orderId mal formado",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es administrador",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "La orden no existe",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public AdminOrderDetailResponse get(@PathVariable UUID orderId) {
		return mapper.toAdminResponse(adminOrderService.get(orderId));
	}

	@PutMapping("/{orderId}/status")
	@Operation(operationId = "adminChangeOrderStatus", summary = "Avanzar el despacho (US6)",
			description = "Destinos admitidos: SHIPPED (desde PAID) y DELIVERED (desde SHIPPED). Otro destino => 400 en `status`; transición no permitida desde el estado vigente => 409 `order-status-conflict`.")
	@ApiResponse(responseCode = "200", description = "Estado actualizado.")
	@ApiResponse(responseCode = "400", description = "Cuerpo u orderId inválidos",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es administrador",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "La orden no existe",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "order-status-conflict.",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public AdminOrderDetailResponse changeStatus(@PathVariable UUID orderId,
			@Valid @RequestBody AdminOrderStatusRequest request) {
		OrderStatus target = OrderStatus.valueOf(Objects.requireNonNull(request.status()));
		return mapper.toAdminResponse(adminOrderService.changeStatus(orderId, target));
	}

}
