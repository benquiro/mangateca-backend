package com.mangateca.api.wishlist.web;

import com.mangateca.api.wishlist.application.WishlistService;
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
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Lista de deseos del cliente autenticado: añadir, quitar y consultar (US1, US2). */
@RestController
@RequestMapping("/api/v1/users/me")
@Tag(name = "Wishlist")
@SecurityRequirement(name = "bearerAuth", scopes = "CUSTOMER")
public class WishlistController {

	private final WishlistService service;

	private final WishlistMapper mapper;

	public WishlistController(WishlistService service, WishlistMapper mapper) {
		this.service = service;
		this.mapper = mapper;
	}

	@PutMapping("/wishlist-items/{productId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "addWishlistItem", summary = "Añadir un producto a mi lista de deseos (US1)",
			description = "Idempotente: si el producto ya está, responde 204 sin cambios y sin comprobar el límite. Orden de comprobación: producto existente y publicado (404) -> ya está (204) -> lista llena, máximo 100 (409 `wishlist-full`) -> alta.")
	@ApiResponse(responseCode = "204", description = "El producto está en la lista.")
	@ApiResponse(responseCode = "400", description = "productId inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "El producto no existe o no está publicado",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "wishlist-full: la lista ya tiene 100 productos.",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public void add(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID productId) {
		service.add(CurrentUser.id(jwt), productId);
	}

	@DeleteMapping("/wishlist-items/{productId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "removeWishlistItem", summary = "Quitar un producto de mi lista de deseos (US1)",
			description = "Idempotente: responde 204 aunque el producto no esté en la lista y sea cual sea su estado.")
	@ApiResponse(responseCode = "204", description = "El producto no está en la lista.")
	@ApiResponse(responseCode = "400", description = "productId inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public void remove(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID productId) {
		service.remove(CurrentUser.id(jwt), productId);
	}

	@GetMapping("/wishlist-items")
	@Operation(operationId = "listWishlistItems", summary = "Mi lista de deseos (US2)",
			description = "Del producto más recientemente añadido al más antiguo, con título, portada, precio y disponibilidad actuales. `price` solo aparece si el producto está publicado, también agotado; `available` exige producto publicado y al menos 1 unidad. Nunca expone las unidades.")
	@ApiResponse(responseCode = "200", description = "Página de elementos de la lista.")
	@ApiResponse(responseCode = "400", description = "Paginación inválida",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public PageResponse<WishlistItemResponse> list(@AuthenticationPrincipal Jwt jwt,
			@Valid @ModelAttribute PageParams pageParams) {
		return PageResponse
			.from(service.page(CurrentUser.id(jwt), pageParams.toPageRequest()).map(mapper::toResponse));
	}

	@GetMapping("/wishlist-product-ids")
	@Operation(operationId = "findWishlistedProductIds", summary = "Cuáles de estos productos están en mi lista (US2)",
			description = "Recibe de 1 a 100 `productId` y devuelve los que están en la lista del cliente, sea cual sea su estado actual. No pagina ni carga los productos.")
	@ApiResponse(responseCode = "200", description = "Subconjunto presente en la lista.")
	@ApiResponse(responseCode = "400", description = "productId ausente, con más de 100 elementos o que no es UUID",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public WishlistProductIdsResponse productIds(@AuthenticationPrincipal Jwt jwt,
			@Valid @ModelAttribute WishlistProductIdsRequest request) {
		List<UUID> requested = Objects.requireNonNull(request.productId());
		return new WishlistProductIdsResponse(List.copyOf(service.productIdsIn(CurrentUser.id(jwt), requested)));
	}

}
