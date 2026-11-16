package com.mangateca.api.cart.web;

import com.mangateca.api.cart.application.GuestCartService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Carrito de un invitado, sin sesión: la credencial opaca viaja en la cabecera {@code Guest-Cart-Token} (nunca en la
 * URL) y {@code current} identifica el carrito de la credencial presentada, como {@code me} el del token (feature 034,
 * US7, research R12). Una credencial inventada, caducada o ya fusionada responde siempre el mismo 404.
 */
@RestController
@RequestMapping("/api/v1/guest-carts")
@Tag(name = "Cart")
public class GuestCartController {

	/** Nombre de la cabecera con la credencial del carrito de invitado. */
	public static final String TOKEN_HEADER = "Guest-Cart-Token";

	static final String TOKEN_FORMAT = "[A-Za-z0-9_-]{43}";

	static final String TOKEN_MESSAGE = "la credencial del carrito debe tener 43 caracteres Base64 URL";

	private static final String TOKEN_DESCRIPTION = "Credencial devuelta al crear el carrito de invitado.";

	private final GuestCartService service;

	private final CartMapper mapper;

	public GuestCartController(GuestCartService service, CartMapper mapper) {
		this.service = service;
		this.mapper = mapper;
	}

	@PostMapping
	@SecurityRequirements
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(operationId = "createGuestCart", summary = "Crear un carrito de invitado (US7)",
			description = "Crea un carrito sin sesión, opcionalmente con una primera línea (mismo cuerpo que `addCartItem`), y devuelve la credencial opaca `guestCartToken`, que no se vuelve a mostrar. Las reglas de cantidad, stock y líneas son las del carrito del cliente; un rechazo de la primera línea no crea el carrito. Sin escrituras durante 30 días el carrito caduca. Límite: 20 creaciones por hora desde la misma IP.")
	@ApiResponse(responseCode = "201", description = "Carrito creado con su credencial",
			content = @Content(mediaType = "application/json",
					schema = @Schema(implementation = GuestCartCreatedResponse.class)))
	@ApiResponse(responseCode = "400", description = "Cuerpo inválido o cantidad fuera de 1..10",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "Producto inexistente o no publicado",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "Producto agotado o stock insuficiente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "429", description = "Demasiadas creaciones; cabecera `Retry-After`",
			headers = @Header(name = HttpHeaders.RETRY_AFTER, schema = @Schema(type = "integer")),
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public GuestCartCreatedResponse create(@RequestBody(required = false) @Valid @Nullable AddCartItemRequest request) {
		return this.mapper.toResponse(this.service.create(request == null ? null : request.toCommand()));
	}

	@GetMapping("/current")
	@SecurityRequirements
	@Operation(operationId = "getGuestCart", summary = "Consultar el carrito de invitado (US7)",
			description = "Devuelve el carrito de la credencial en `Guest-Cart-Token`, con la misma forma que `getMyCart`. No renueva el plazo de caducidad. Credencial inventada, caducada o ya fusionada: el mismo 404.")
	@ApiResponse(responseCode = "200", description = "Carrito completo",
			content = @Content(mediaType = "application/json", schema = @Schema(implementation = CartResponse.class)))
	@ApiResponse(responseCode = "400", description = "Cabecera ausente o mal formada",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "Credencial inválida, caducada o ya fusionada",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public CartResponse get(@Parameter(description = TOKEN_DESCRIPTION) @RequestHeader(TOKEN_HEADER) @Pattern(
			regexp = TOKEN_FORMAT, message = TOKEN_MESSAGE) String token) {
		return this.mapper.toResponse(this.service.get(token));
	}

	@PostMapping("/current/items")
	@SecurityRequirements
	@Operation(operationId = "addGuestCartItem", summary = "Agregar un producto al carrito de invitado (US7)",
			description = "Mismas reglas y orden de comprobación que `addCartItem`: producto inexistente o no publicado (404), cantidad resultante mayor que 10 (400), stock 0 (409 `product-out-of-stock`), cantidad mayor que el stock (409 `cart-insufficient-stock`) y línea nueva con 50 líneas (409 `cart-full`). Renueva el plazo de caducidad.")
	@ApiResponse(responseCode = "200", description = "Carrito completo",
			content = @Content(mediaType = "application/json", schema = @Schema(implementation = CartResponse.class)))
	@ApiResponse(responseCode = "400", description = "Cuerpo o cabecera inválidos",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "Credencial inválida o producto no publicado",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "Producto agotado, stock insuficiente o carrito lleno",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public CartResponse add(
			@Parameter(description = TOKEN_DESCRIPTION) @RequestHeader(TOKEN_HEADER) @Pattern(regexp = TOKEN_FORMAT,
					message = TOKEN_MESSAGE) String token,
			@Valid @RequestBody AddCartItemRequest request) {
		return this.mapper.toResponse(this.service.add(token, request.toCommand()));
	}

	@DeleteMapping("/current/items")
	@SecurityRequirements
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "clearGuestCart", summary = "Vaciar el carrito de invitado (US7)",
			description = "Quita todas las líneas del carrito de la credencial; el carrito sigue existiendo. Renueva el plazo de caducidad si había líneas.")
	@ApiResponse(responseCode = "204", description = "Carrito vaciado")
	@ApiResponse(responseCode = "400", description = "Cabecera ausente o mal formada",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "Credencial inválida, caducada o ya fusionada",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public void clear(@Parameter(description = TOKEN_DESCRIPTION) @RequestHeader(TOKEN_HEADER) @Pattern(
			regexp = TOKEN_FORMAT, message = TOKEN_MESSAGE) String token) {
		this.service.clear(token);
	}

	@PutMapping("/current/items/{productId}")
	@SecurityRequirements
	@Operation(operationId = "updateGuestCartItem", summary = "Fijar la cantidad de una línea del carrito de invitado (US7)",
			description = "Misma regla que `setCartItemQuantity`: cantidad absoluta entre 1 y 10; línea inexistente o producto no publicado (404); reducir siempre se acepta; subirla por encima del stock (409 `product-out-of-stock` o `cart-insufficient-stock`).")
	@ApiResponse(responseCode = "200", description = "Carrito completo",
			content = @Content(mediaType = "application/json", schema = @Schema(implementation = CartResponse.class)))
	@ApiResponse(responseCode = "400", description = "Cuerpo, identificador o cabecera inválidos",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "Credencial inválida, línea inexistente o producto no publicado",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "Producto agotado o stock insuficiente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public CartResponse update(
			@Parameter(description = TOKEN_DESCRIPTION) @RequestHeader(TOKEN_HEADER) @Pattern(regexp = TOKEN_FORMAT,
					message = TOKEN_MESSAGE) String token,
			@PathVariable UUID productId, @Valid @RequestBody SetCartItemQuantityRequest request) {
		return this.mapper
			.toResponse(this.service.changeQuantity(token, productId, Objects.requireNonNull(request.quantity())));
	}

	@DeleteMapping("/current/items/{productId}")
	@SecurityRequirements
	@Operation(operationId = "removeGuestCartItem", summary = "Quitar una línea del carrito de invitado (US7)",
			description = "Quita la línea de un producto en cualquier estado; un producto que no está en el carrito responde 404.")
	@ApiResponse(responseCode = "200", description = "Carrito completo",
			content = @Content(mediaType = "application/json", schema = @Schema(implementation = CartResponse.class)))
	@ApiResponse(responseCode = "400", description = "Identificador o cabecera inválidos",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "Credencial inválida o línea inexistente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public CartResponse remove(
			@Parameter(description = TOKEN_DESCRIPTION) @RequestHeader(TOKEN_HEADER) @Pattern(regexp = TOKEN_FORMAT,
					message = TOKEN_MESSAGE) String token,
			@PathVariable UUID productId) {
		return this.mapper.toResponse(this.service.remove(token, productId));
	}

}
