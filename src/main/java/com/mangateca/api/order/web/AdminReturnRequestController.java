package com.mangateca.api.order.web;

import com.mangateca.api.identity.AccountEmails;
import com.mangateca.api.order.application.returns.AdminReturnRequestService;
import com.mangateca.api.order.domain.AdminActor;
import com.mangateca.api.order.domain.ReturnStatus;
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
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Solicitudes de devolución de todos los clientes para el administrador (feature 034, US11). Rol ADMIN. */
@RestController
@RequestMapping("/api/v1/admin/return-requests")
@Tag(name = "Admin Returns")
public class AdminReturnRequestController {

	private final AdminReturnRequestService service;

	private final OrderMapper mapper;

	private final AccountEmails accountEmails;

	public AdminReturnRequestController(AdminReturnRequestService service, OrderMapper mapper,
			AccountEmails accountEmails) {
		this.service = service;
		this.mapper = mapper;
		this.accountEmails = accountEmails;
	}

	@GetMapping
	@Operation(operationId = "listReturnRequests", summary = "Listar las solicitudes de devolución (US11)",
			description = "De la más reciente a la más antigua, con un filtro opcional por `status`. Solo lectura.")
	@ApiResponse(responseCode = "200", description = "Página de solicitudes.")
	@ApiResponse(responseCode = "400", description = "Estado o paginación inválidos",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es administrador",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public PageResponse<ReturnRequestResponse> list(@RequestParam(required = false) @Nullable ReturnStatus status,
			@Valid @ModelAttribute PageParams pageParams) {
		return PageResponse.from(service.list(status, pageParams.page(), pageParams.size()).map(mapper::toResponse));
	}

	@GetMapping("/{id}")
	@Operation(operationId = "getReturnRequest", summary = "Detalle de una solicitud de devolución (US11)")
	@ApiResponse(responseCode = "200", description = "Solicitud.")
	@ApiResponse(responseCode = "400", description = "id mal formado",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es administrador",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "La solicitud no existe",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public ReturnRequestResponse get(@PathVariable UUID id) {
		return mapper.toResponse(service.get(id));
	}

	@PutMapping("/{id}/status")
	@Operation(operationId = "decideReturnRequest", summary = "Aceptar o rechazar una solicitud pendiente (US11)",
			description = "Solo desde `PENDING` (409 `return-request-state` en otro caso). `ACCEPTED` deja la solicitud esperando la recepción del producto; `REJECTED` exige `comment` (400 sin él) y libera las unidades. Tras confirmar, el cliente recibe un correo (`RETURN_ACCEPTED` o `RETURN_REJECTED`, este con el comentario como motivo); un fallo de correo no cambia la respuesta.")
	@ApiResponse(responseCode = "200", description = "Solicitud actualizada.")
	@ApiResponse(responseCode = "400", description = "Cuerpo inválido o rechazo sin comentario",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es administrador",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "La solicitud no existe",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "return-request-state: la solicitud no está pendiente.",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public ReturnRequestResponse decide(@AuthenticationPrincipal @Nullable Jwt jwt, @PathVariable UUID id,
			@Valid @RequestBody DecideReturnRequestRequest request) {
		return mapper.toResponse(
				service.decide(id, Objects.requireNonNull(request.status()), request.comment(), resolveActor(jwt)));
	}

	@PutMapping("/{id}/receipt")
	@Operation(operationId = "confirmReturnReceipt",
			summary = "Confirmar la recepción: reembolsa y repone el stock (idempotente, US11)",
			description = "Desde `ACCEPTED` o `REFUND_FAILED` reembolsa por la pasarela el importe de las líneas con una clave estable por solicitud y, solo si responde, marca `REFUNDED` y repone el stock con un movimiento `RETURN` con el id del pedido. Repetirla sobre una solicitud `REFUNDED` responde 200 sin reembolsar ni reponer otra vez. Si la pasarela falla (502 `refund-failed`) la solicitud queda `REFUND_FAILED` sin tocar el stock y se reintenta con la misma llamada. Al reembolsar por primera vez, el cliente recibe el correo `RETURN_REFUNDED` tras confirmar (repetirla no lo reenvía).")
	@ApiResponse(responseCode = "200", description = "REFUNDED (también si ya lo estaba).")
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es administrador",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "La solicitud no existe",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "return-request-state: la solicitud está pendiente o rechazada.",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "502", description = "refund-failed: la solicitud queda REFUND_FAILED; reintentar.",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public ReturnRequestResponse confirmReceipt(@AuthenticationPrincipal @Nullable Jwt jwt, @PathVariable UUID id) {
		return mapper.toResponse(service.confirmReceipt(id, resolveActor(jwt)));
	}

	private @Nullable AdminActor resolveActor(@Nullable Jwt jwt) {
		if (jwt == null) {
			return null;
		}
		UUID adminId = TokenClaims.subject(jwt);
		return new AdminActor(adminId, TokenClaims.resolveEmail(adminId, accountEmails));
	}

}
