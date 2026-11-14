package com.mangateca.api.wishlist.web;

import com.mangateca.api.wishlist.application.RestockEmailPreferenceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Objects;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Preferencia de correo del aviso de reposición del cliente autenticado (feature 012, FR-028). */
@RestController
@RequestMapping("/api/v1/users/me/restock-email-preference")
@Tag(name = "Restock Alerts")
@SecurityRequirement(name = "bearerAuth", scopes = "CUSTOMER")
public class RestockEmailPreferenceController {

	private final RestockEmailPreferenceService service;

	public RestockEmailPreferenceController(RestockEmailPreferenceService service) {
		this.service = service;
	}

	@GetMapping
	@Operation(operationId = "getRestockEmailPreference", summary = "Mi preferencia del correo de reposición",
			description = "Devuelve si el cliente autenticado (rol CUSTOMER) recibe un correo cuando un producto agotado de su lista de deseos vuelve a tener stock. Sin preferencia guardada es `true`. No modifica datos.")
	@ApiResponse(responseCode = "200", description = "Estado de la preferencia.")
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public RestockEmailPreferenceResponse get(@AuthenticationPrincipal Jwt jwt) {
		return new RestockEmailPreferenceResponse(service.isEnabled(CurrentUser.id(jwt)));
	}

	@PutMapping
	@Operation(operationId = "updateRestockEmailPreference", summary = "Cambiar mi preferencia del correo de reposición",
			description = "Activa o desactiva el correo de reposición del cliente autenticado (rol CUSTOMER). Es idempotente: repetir el valor actual responde 200 sin cambios. Desactivarlo no impide los avisos dentro de la tienda y reactivarlo no envía los avisos anteriores.")
	@ApiResponse(responseCode = "200", description = "Estado resultante de la preferencia.")
	@ApiResponse(responseCode = "400", description = "`enabled` ausente o campos no permitidos",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public RestockEmailPreferenceResponse update(@AuthenticationPrincipal Jwt jwt,
			@Valid @RequestBody RestockEmailPreferenceDto request) {
		return new RestockEmailPreferenceResponse(
				service.update(CurrentUser.id(jwt), Objects.requireNonNull(request.enabled())));
	}

}
