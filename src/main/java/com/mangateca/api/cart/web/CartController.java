package com.mangateca.api.cart.web;

import com.mangateca.api.cart.application.CartQueryService;
import com.mangateca.api.cart.application.CartService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Carrito del cliente autenticado. El carrito sale siempre del {@code sub} del token: {@code me} es un segmento
 * literal y ninguna ruta ni cuerpo lleva identificadores de cliente o carrito (FR-016, research R4).
 */
@RestController
@RequestMapping("/api/v1/carts/me")
@Tag(name = "Cart",
		description = "Carrito de compras del cliente autenticado (rol `CUSTOMER`): consultarlo, agregar productos, cambiar cantidades, quitar líneas y vaciarlo. Cada cliente tiene un único carrito, con hasta 50 productos distintos y de 1 a 10 unidades por producto. El carrito no reserva stock: la reserva ocurre al crear la orden (área Orders).")
@SecurityRequirement(name = "bearerAuth", scopes = "CUSTOMER")
public class CartController {

	private final CartQueryService queryService;

	private final CartService cartService;

	private final CartMapper mapper;

	public CartController(CartQueryService queryService, CartService cartService, CartMapper mapper) {
		this.queryService = queryService;
		this.cartService = cartService;
		this.mapper = mapper;
	}

	@GetMapping
	@Operation(operationId = "getMyCart", summary = "Consultar el carrito con costo de envío (US1, US2)",
			description = "Devuelve el carrito del cliente autenticado (rol `CUSTOMER`) con el precio, la disponibilidad y el subtotal de cada línea vigentes, más `productsSubtotal` (solo líneas `AVAILABLE`), `shippingCost` (tarifa plana o `0` si alcanza el umbral de envío gratis o no hay líneas disponibles), `total` (`productsSubtotal + shippingCost`; desde `1.1.0` incluye el envío), `missingForFreeShipping` y `totalQuantity`. Si el cliente aún no tiene carrito responde un carrito vacío, sin crearlo. Ninguna respuesta revela cantidades de stock.")
	@ApiResponse(responseCode = "200", description = "Carrito completo del cliente",
			content = @Content(mediaType = "application/json", schema = @Schema(implementation = CartResponse.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public CartResponse get(@AuthenticationPrincipal Jwt jwt) {
		return mapper.toResponse(queryService.get(customerId(jwt)));
	}

	@PostMapping("/items")
	@Operation(operationId = "addCartItem", summary = "Agregar un producto (US1)",
			description = "Agrega un producto publicado al carrito del cliente autenticado (rol `CUSTOMER`); crea el carrito si aún no existe. Si el producto ya está en el carrito, suma la cantidad a su línea; si no, crea una línea al final. Orden de comprobación: cuerpo (400) -> producto inexistente, en borrador o despublicado (404) -> cantidad resultante > 10 (400, campo `quantity`) -> stock 0 (409 `product-out-of-stock`) -> cantidad resultante > stock (409 `cart-insufficient-stock`) -> línea nueva con 50 líneas (409 `cart-full`). Un rechazo no cambia el carrito. No reserva stock.")
	@ApiResponse(responseCode = "200", description = "Carrito completo del cliente",
			content = @Content(mediaType = "application/json", schema = @Schema(implementation = CartResponse.class)))
	@ApiResponse(responseCode = "400", description = "Cuerpo inválido o cantidad resultante fuera de 1..10",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "Producto inexistente o no publicado",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "Producto agotado, stock insuficiente o carrito lleno; el carrito no cambia",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public CartResponse add(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AddCartItemRequest request) {
		return mapper.toResponse(cartService.add(customerId(jwt), request.toCommand()));
	}

	@PutMapping("/items/{productId}")
	@Operation(operationId = "setCartItemQuantity", summary = "Fijar la cantidad de una línea (US3)",
			description = "Fija la cantidad de una línea del carrito del cliente autenticado (rol `CUSTOMER`) a un valor absoluto entre 1 y 10, sin sumarla a la actual. Línea inexistente o producto no publicado (línea `UNAVAILABLE`) => 404. Reducir la cantidad siempre se acepta. Si la cantidad nueva es mayor o igual que la actual y mayor que el stock: 409 `product-out-of-stock` con stock 0, si no 409 `cart-insufficient-stock`. Un rechazo no cambia el carrito.")
	@ApiResponse(responseCode = "200", description = "Carrito completo del cliente",
			content = @Content(mediaType = "application/json", schema = @Schema(implementation = CartResponse.class)))
	@ApiResponse(responseCode = "400", description = "Cuerpo o identificador no válido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "Línea inexistente o producto no publicado",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "Producto agotado o stock insuficiente; el carrito no cambia",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public CartResponse setQuantity(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID productId,
			@Valid @RequestBody SetCartItemQuantityRequest request) {
		return mapper.toResponse(
				cartService.changeQuantity(customerId(jwt), productId, Objects.requireNonNull(request.quantity())));
	}

	@DeleteMapping("/items/{productId}")
	@Operation(operationId = "removeCartItem", summary = "Quitar una línea (US3)",
			description = "Quita del carrito del cliente autenticado (rol `CUSTOMER`) la línea de un producto, sea cual sea el estado de la línea (disponible, agotada o no publicada), y devuelve el carrito resultante. Un producto que no está en el carrito responde 404.")
	@ApiResponse(responseCode = "200", description = "Carrito completo del cliente",
			content = @Content(mediaType = "application/json", schema = @Schema(implementation = CartResponse.class)))
	@ApiResponse(responseCode = "400", description = "Identificador mal formado",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "El producto no está en el carrito",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public CartResponse remove(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID productId) {
		return mapper.toResponse(cartService.remove(customerId(jwt), productId));
	}

	@DeleteMapping("/items")
	@Operation(operationId = "clearCart", summary = "Vaciar el carrito (US3)",
			description = "Quita todas las líneas del carrito del cliente autenticado (rol `CUSTOMER`). Vaciar un carrito que ya está vacío o que no existe también responde 200, con un carrito vacío.")
	@ApiResponse(responseCode = "200", description = "Carrito completo del cliente",
			content = @Content(mediaType = "application/json", schema = @Schema(implementation = CartResponse.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public CartResponse clear(@AuthenticationPrincipal Jwt jwt) {
		return mapper.toResponse(cartService.clear(customerId(jwt)));
	}

	/** UUID del cliente desde el {@code sub} del token; ausente o mal formado → 401 (research R4). */
	private static UUID customerId(Jwt jwt) {
		String subject = jwt.getSubject();
		if (subject == null) {
			throw new CartTokenException();
		}
		try {
			return UUID.fromString(subject);
		}
		catch (IllegalArgumentException ex) {
			throw new CartTokenException();
		}
	}

}
