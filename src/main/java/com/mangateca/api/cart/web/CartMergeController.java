package com.mangateca.api.cart.web;

import com.mangateca.api.cart.application.CartMergeService;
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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Fusión del carrito de invitado en el del cliente autenticado (feature 034, US7, FR-018). */
@RestController
@RequestMapping("/api/v1/carts/me/merges")
@Tag(name = "Cart")
@SecurityRequirement(name = "bearerAuth", scopes = "CUSTOMER")
public class CartMergeController {

	private final CartMergeService service;

	private final CartMapper mapper;

	public CartMergeController(CartMergeService service, CartMapper mapper) {
		this.service = service;
		this.mapper = mapper;
	}

	@PostMapping
	@Operation(operationId = "mergeGuestCart", summary = "Fusionar un carrito de invitado (US7)",
			description = "Para llamar justo después de iniciar sesión o registrarse (rol `CUSTOMER`). Suma las cantidades del carrito de invitado a las del cliente y recorta cada línea a 10 unidades, al stock vigente y a 50 líneas; las líneas recortadas u omitidas se informan en `adjustedLines`. El carrito de invitado se elimina: repetir la fusión con la misma credencial responde 404 y no cambia el carrito del cliente. Una credencial inventada, caducada o ya fusionada responde el mismo 404.")
	@ApiResponse(responseCode = "200", description = "Carrito del cliente tras la fusión y líneas ajustadas",
			content = @Content(mediaType = "application/json",
					schema = @Schema(implementation = MergeGuestCartResponse.class)))
	@ApiResponse(responseCode = "400", description = "Credencial mal formada",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "Credencial inválida, caducada o ya fusionada",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public MergeGuestCartResponse merge(@AuthenticationPrincipal Jwt jwt,
			@Valid @RequestBody MergeGuestCartRequest request) {
		return this.mapper.toResponse(this.service.merge(CartController.customerId(jwt),
				Objects.requireNonNull(request.guestCartToken())));
	}

}
