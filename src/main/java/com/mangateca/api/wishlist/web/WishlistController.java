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
@Tag(name = "Wishlist", description = "Lista de deseos del cliente autenticado (rol CUSTOMER): guardar o quitar productos publicados, consultar la lista con título, portada, precio y disponibilidad actuales y comprobar cuáles de varios productos ya están en ella. Cada cliente puede guardar hasta 100 productos. Si un producto agotado de la lista vuelve a tener stock, se genera un aviso en el área Restock Alerts.")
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
			description = "Añade un producto publicado a la lista de deseos del cliente autenticado (rol CUSTOMER). Es idempotente: si el producto ya está en la lista, responde 204 sin cambios y sin comprobar el límite. Mientras el producto esté en la lista, el cliente recibirá un aviso de reposición cuando ese producto, estando agotado, vuelva a tener stock. Orden de comprobación: producto existente y publicado (404) -> ya está (204) -> lista llena, máximo 100 (409 `wishlist-full`) -> alta.")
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
			description = "Quita un producto de la lista de deseos del cliente autenticado (rol CUSTOMER). Es idempotente: responde 204 aunque el producto no esté en la lista y sea cual sea su estado actual. Tras quitarlo, el producto deja de generar avisos de reposición nuevos para el cliente.")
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
			description = "Lista, paginada y del producto añadido más recientemente al más antiguo, la lista de deseos del cliente autenticado (rol CUSTOMER), con título, portada, precio y disponibilidad actuales de cada producto. `price` solo aparece si el producto está publicado, aunque esté agotado; `available` es verdadero solo si el producto está publicado y tiene al menos 1 unidad. Nunca expone el número de unidades. No modifica datos.")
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
			description = "Recibe de 1 a 100 valores `productId` (parámetro repetido) y devuelve cuáles de ellos están en la lista de deseos del cliente autenticado (rol CUSTOMER), sea cual sea su estado actual. Sirve para marcar el icono de favorito en un listado sin cargar toda la lista: no pagina ni carga los productos. No modifica datos.")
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
