package com.mangateca.api.order.web;

import com.mangateca.api.identity.AccountEmails;
import com.mangateca.api.order.application.admin.AdminOrderService;
import com.mangateca.api.order.application.admin.AdminStatusChangeCommand;
import com.mangateca.api.order.application.admin.CorrectShipmentCommand;
import com.mangateca.api.order.application.admin.ShipmentData;
import com.mangateca.api.order.domain.AdminActor;
import com.mangateca.api.order.domain.Carrier;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.domain.TrackingNumber;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Órdenes de todos los clientes para el administrador (US6). Rol ADMIN por URL y por {@code @PreAuthorize}. */
@RestController
@RequestMapping("/api/v1/admin/orders")
@Tag(name = "Admin Orders")
public class AdminOrderController {

	private final AdminOrderService adminOrderService;

	private final OrderMapper mapper;

	private final AccountEmails accountEmails;

	public AdminOrderController(AdminOrderService adminOrderService, OrderMapper mapper, AccountEmails accountEmails) {
		this.adminOrderService = adminOrderService;
		this.mapper = mapper;
		this.accountEmails = accountEmails;
	}

	@GetMapping
	@Operation(operationId = "adminListOrders", summary = "Listar y filtrar todas las órdenes (US2)",
			description = "Filtros opcionales y combinables (todos deben cumplirse). Orden: de la más reciente a la más antigua. `page.totalElements` es el total de órdenes que cumplen los filtros. Valores vacíos de `status` se ignoran; repetidos cuentan una vez. Sin coincidencias => página vacía con total 0.")
	@ApiResponse(responseCode = "200", description = "Página de órdenes que cumplen los filtros.")
	@ApiResponse(responseCode = "400", description = "Filtro o paginación inválidos",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es administrador",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public PageResponse<AdminOrderSummaryResponse> list(@Valid @ModelAttribute AdminOrderSearchParams searchParams,
			@Valid @ModelAttribute PageParams pageParams) {
		return PageResponse.from(adminOrderService.list(searchParams.toCriteria(), pageParams.page(), pageParams.size())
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
	@Operation(operationId = "adminChangeOrderStatus", summary = "Avanzar el despacho o cancelar la orden (US1, US3)",
			description = "Orden de comprobación: cuerpo (400) -> orden (404) -> plazo de pago vencido de una orden PENDING_PAYMENT (la orden expira con motivo EXPIRED y su stock vuelve; 409 `order-status-conflict`) -> transición no permitida desde el estado vigente o, al cancelar, `expectedStatus` distinto del vigente (409 `order-status-conflict`, sin cambios ni correo) -> efecto. `SHIPPED` (desde `PAID`): exige `carrier` y `trackingNumber`, `note` opcional; envía el correo `ORDER_SHIPPED` tras confirmar (un fallo de correo no cambia la respuesta). `DELIVERED` (desde `SHIPPED`): `note` opcional; enviar `carrier` o `trackingNumber` responde 400. `CANCELLED` (desde `PENDING_PAYMENT` o `PAID`): `note` y `expectedStatus` obligatorios, motivo ADMIN, enviar `carrier` o `trackingNumber` responde 400; desde `PAID` reembolsa el total y, si la pasarela falla, 503 `payment-gateway-unavailable` sin cambios.")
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
	@ApiResponse(responseCode = "503", description = "La pasarela no pudo reembolsar; la orden sigue PAID sin cambios.",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public AdminOrderDetailResponse changeStatus(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID orderId,
			@io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
					content = @Content(mediaType = "application/json",
							schema = @Schema(implementation = AdminOrderStatusRequest.class),
							examples = {
									@ExampleObject(name = "ship",
											value = "{\"status\":\"SHIPPED\",\"carrier\":\"CHILEXPRESS\",\"trackingNumber\":\"99123456789\",\"note\":\"Caja 2 de 2\"}"),
									@ExampleObject(name = "shipWithoutTracking", summary = "400 en trackingNumber",
											value = "{\"status\":\"SHIPPED\",\"carrier\":\"STARKEN\"}") })) @Valid @RequestBody AdminOrderStatusRequest request) {
		UUID adminId = TokenClaims.subject(jwt);
		AdminActor by = new AdminActor(adminId, TokenClaims.resolveEmail(adminId, accountEmails));
		OrderStatus target = OrderStatus.valueOf(Objects.requireNonNull(request.status()));
		AdminStatusChangeCommand command;
		if (target == OrderStatus.CANCELLED) {
			command = new AdminStatusChangeCommand.Cancel(orderId,
					OrderStatus.valueOf(Objects.requireNonNull(request.expectedStatus())),
					Objects.requireNonNull(request.note()), by);
		}
		else {
			@Nullable ShipmentData shipment = target == OrderStatus.SHIPPED
					? new ShipmentData(Carrier.valueOf(Objects.requireNonNull(request.carrier())),
							new TrackingNumber(Objects.requireNonNull(request.trackingNumber())))
					: null;
			command = new AdminStatusChangeCommand.Advance(orderId, target, request.note(), shipment, by);
		}
		return mapper.toAdminResponse(adminOrderService.changeStatus(command));
	}

	@PutMapping("/{orderId}/shipment")
	@Operation(operationId = "adminCorrectOrderShipment",
			summary = "Corregir transportista y guía de una orden enviada (US5, FR-022–FR-025)",
			description = "Solo rol ADMIN. Orden de comprobación: cuerpo (400) -> orden (404) -> la orden no está SHIPPED (409 `order-status-conflict`, sin cambios) -> efecto. Valores iguales a los vigentes: 200 sin registro ni correo. Con cambio: guarda los datos, conserva shippedAt, registra la corrección y la auditoría, y envía un correo ORDER_SHIPPED con los datos nuevos tras confirmar.")
	@ApiResponse(responseCode = "200", description = "Despacho vigente (corregido o sin cambios).")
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
	public AdminOrderDetailResponse correctShipment(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID orderId,
			@Valid @RequestBody ShipmentCorrectionRequest request) {
		UUID adminId = TokenClaims.subject(jwt);
		AdminActor by = new AdminActor(adminId, TokenClaims.resolveEmail(adminId, accountEmails));
		CorrectShipmentCommand command = new CorrectShipmentCommand(orderId,
				Carrier.valueOf(Objects.requireNonNull(request.carrier())),
				new TrackingNumber(Objects.requireNonNull(request.trackingNumber())), by);
		return mapper.toAdminResponse(adminOrderService.correctShipment(command));
	}

}
