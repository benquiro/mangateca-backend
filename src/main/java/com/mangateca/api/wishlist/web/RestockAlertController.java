package com.mangateca.api.wishlist.web;

import com.mangateca.api.wishlist.application.RestockAlertService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Avisos de vuelta de stock del cliente autenticado: consultar, contar y marcar como leídos (US4). */
@RestController
@RequestMapping("/api/v1/users/me/restock-alerts")
@Tag(name = "Restock Alerts", description = "Avisos de vuelta de stock del cliente autenticado (rol CUSTOMER). Se genera un aviso por cliente cuando un producto agotado de su lista de deseos vuelve a tener stock y está publicado. Permite consultarlos, contar los no leídos y marcarlos como leídos (uno o todos); los avisos no se pueden desmarcar ni borrar.")
@SecurityRequirement(name = "bearerAuth", scopes = "CUSTOMER")
public class RestockAlertController {

	private final RestockAlertService service;

	private final WishlistMapper mapper;

	public RestockAlertController(RestockAlertService service, WishlistMapper mapper) {
		this.service = service;
		this.mapper = mapper;
	}

	@GetMapping
	@Operation(operationId = "listRestockAlerts", summary = "Mis avisos de vuelta de stock (US4)",
			description = "Lista, paginados y del más reciente al más antiguo (empate por id descendente), los avisos de vuelta de stock del cliente autenticado (rol CUSTOMER), leídos y sin leer. Cada aviso trae el título, la portada y la disponibilidad actuales del producto, aunque haya sido despublicado, y el indicador `read`. No modifica datos.")
	@ApiResponse(responseCode = "200", description = "Página de avisos.")
	@ApiResponse(responseCode = "400", description = "Paginación inválida",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public PageResponse<RestockAlertResponse> list(@AuthenticationPrincipal Jwt jwt,
			@Valid @ModelAttribute PageParams pageParams) {
		return PageResponse
			.from(service.page(CurrentUser.id(jwt), pageParams.toPageRequest()).map(mapper::toResponse));
	}

	@GetMapping("/unread-count")
	@Operation(operationId = "countUnreadRestockAlerts", summary = "Recuento de mis avisos sin leer (US4)",
			description = "Devuelve cuántos avisos de vuelta de stock del cliente autenticado (rol CUSTOMER) siguen sin leer; es 0 si no tiene ninguno. Pensado para mostrar un indicador numérico sin descargar la lista. No modifica datos.")
	@ApiResponse(responseCode = "200", description = "Recuento.")
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public UnreadCountResponse unreadCount(@AuthenticationPrincipal Jwt jwt) {
		return new UnreadCountResponse(service.unreadCount(CurrentUser.id(jwt)));
	}

	@PutMapping("/read-status")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "markAllRestockAlertsRead", summary = "Marcar todos mis avisos como leídos (US4)",
			description = "Marca como leídos todos los avisos del cliente autenticado (rol CUSTOMER) en una sola operación; el cuerpo debe ser `{\"read\": true}`, porque marcar como no leído no está permitido. Es idempotente: si no hay avisos sin leer, responde 204 sin cambios. No afecta a los avisos de otros clientes.")
	@ApiResponse(responseCode = "204", description = "Ningún aviso propio queda sin leer.")
	@ApiResponse(responseCode = "400", description = "Cuerpo inválido: read debe ser true",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public void markAllRead(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ReadStatusRequest request) {
		service.markAllRead(CurrentUser.id(jwt));
	}

	@PutMapping("/{alertId}/read-status")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "markRestockAlertRead", summary = "Marcar un aviso propio como leído (US4)",
			description = "Marca como leído un aviso del cliente autenticado (rol CUSTOMER); el cuerpo debe ser `{\"read\": true}`, porque marcar como no leído no está permitido. Es idempotente: si el aviso ya estaba leído, responde 204 sin cambios. Si el aviso no existe o es de otro cliente, responde 404 sin distinguir ambos casos.")
	@ApiResponse(responseCode = "204", description = "El aviso está leído.")
	@ApiResponse(responseCode = "400", description = "Cuerpo o alertId inválidos",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "El aviso no existe o no es del cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public void markRead(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID alertId,
			@Valid @RequestBody ReadStatusRequest request) {
		service.markRead(CurrentUser.id(jwt), alertId);
	}

}
