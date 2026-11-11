package com.mangateca.api.order.web;

import com.mangateca.api.order.application.OrderCancellationService;
import com.mangateca.api.order.application.OrderCheckoutService;
import com.mangateca.api.order.application.OrderDetail;
import com.mangateca.api.order.application.OrderPaymentService;
import com.mangateca.api.order.application.OrderQueryService;
import com.mangateca.api.order.application.PayOrderCommand;
import com.mangateca.api.order.application.PlaceOrderCommand;
import com.mangateca.api.order.domain.OrderStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.net.URI;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Órdenes del cliente autenticado. El cliente sale siempre del {@code sub} del token y su correo del claim
 * {@code email}; ninguna ruta ni cuerpo lleva identificadores de cliente (research R4).
 */
@RestController
@RequestMapping("/api/v1/orders")
@Tag(name = "Orders")
public class OrderController {

	private static final String EMAIL_CLAIM = "email";

	private final OrderCheckoutService checkoutService;

	private final OrderPaymentService paymentService;

	private final OrderQueryService queryService;

	private final OrderCancellationService cancellationService;

	private final OrderMapper mapper;

	public OrderController(OrderCheckoutService checkoutService, OrderPaymentService paymentService,
			OrderQueryService queryService, OrderCancellationService cancellationService, OrderMapper mapper) {
		this.checkoutService = checkoutService;
		this.paymentService = paymentService;
		this.queryService = queryService;
		this.cancellationService = cancellationService;
		this.mapper = mapper;
	}

	@GetMapping
	@Operation(operationId = "listMyOrders", summary = "Listar mis órdenes (US3)",
			description = "Órdenes del cliente, de la más reciente a la más antigua, con filtro opcional por estado.")
	@ApiResponse(responseCode = "200", description = "Órdenes del cliente, de la más reciente a la más antigua.")
	@ApiResponse(responseCode = "400", description = "Estado o paginación inválidos",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public PageResponse<OrderSummaryResponse> list(@AuthenticationPrincipal Jwt jwt,
			@RequestParam(required = false) @Nullable OrderStatus status,
			@Valid @ModelAttribute PageParams pageParams) {
		return PageResponse.from(queryService.list(customerId(jwt), status, pageParams.page(), pageParams.size())
			.map(mapper::toResponse));
	}

	@GetMapping("/{orderId}")
	@Operation(operationId = "getMyOrder", summary = "Detalle de una orden propia (US3)")
	@ApiResponse(responseCode = "200", description = "Detalle.")
	@ApiResponse(responseCode = "400", description = "orderId mal formado",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "La orden no existe o es de otro cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public OrderDetailResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID orderId) {
		return mapper.toResponse(queryService.get(customerId(jwt), orderId));
	}

	@PostMapping("/{orderId}/payments")
	@Operation(operationId = "payOrder", summary = "Pagar la orden (US2)",
			description = "Orden de comprobación: cuerpo (400) -> orden propia (404) -> plazo vencido (expira la orden, 409 `order-status-conflict`) -> estado distinto de PENDING_PAYMENT (409 `order-status-conflict`, sin invocar a la pasarela) -> cobro por el total de la orden. Rechazado => 409 `payment-declined`, el intento queda registrado y la orden sigue PENDING_PAYMENT. Pasarela caída => 503, sin intento registrado.")
	@ApiResponse(responseCode = "200", description = "Pago aprobado; la orden queda PAID.")
	@ApiResponse(responseCode = "400", description = "Cuerpo u orderId inválidos",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "La orden no existe o es de otro cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "payment-declined u order-status-conflict.",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "503", description = "payment-gateway-unavailable.",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public OrderDetailResponse pay(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID orderId,
			@Valid @RequestBody PayOrderRequest request) {
		return mapper.toResponse(paymentService
			.pay(new PayOrderCommand(customerId(jwt), orderId, Objects.requireNonNull(request.paymentToken()))));
	}

	@PutMapping("/{orderId}/status")
	@Operation(operationId = "cancelMyOrder", summary = "Cancelar una orden propia pendiente (US4)",
			description = "Orden de comprobación: cuerpo (400; solo se admite `CANCELLED`) -> orden propia (404) -> plazo vencido (expira la orden, 409 `order-status-conflict`) -> estado distinto de PENDING_PAYMENT (409 `order-status-conflict`). Cancelada => CANCELLED con motivo CUSTOMER y el stock vuelve.")
	@ApiResponse(responseCode = "200", description = "Orden cancelada; el stock vuelve.")
	@ApiResponse(responseCode = "400", description = "Cuerpo u orderId inválidos",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "La orden no existe o es de otro cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "order-status-conflict.",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public OrderDetailResponse cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID orderId,
			@Valid @RequestBody CustomerOrderStatusRequest request) {
		return mapper.toResponse(cancellationService.cancel(customerId(jwt), orderId));
	}

	@PostMapping
	@Operation(operationId = "placeOrder", summary = "Crear la orden desde el carrito (US1)",
			description = "Orden de comprobación: cuerpo (400) -> carrito vacío (409 `cart-empty`) -> alguna línea no comprable (409 `cart-not-purchasable`, con todas las líneas afectadas) -> `expectedTotal` distinto del total con precios vigentes (409 `order-total-changed`). Un rechazo no crea la orden ni cambia el carrito ni el stock.")
	@ApiResponse(responseCode = "201", description = "Orden creada en PENDING_PAYMENT.",
			content = @Content(mediaType = "application/json", schema = @Schema(implementation = OrderDetailResponse.class)))
	@ApiResponse(responseCode = "400", description = "Cuerpo inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "cart-empty, cart-not-purchasable u order-total-changed.",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public ResponseEntity<OrderDetailResponse> place(@AuthenticationPrincipal Jwt jwt,
			@Valid @RequestBody PlaceOrderRequest request) {
		PlaceOrderCommand command = new PlaceOrderCommand(customerId(jwt), customerEmail(jwt),
				BigDecimal.valueOf(Objects.requireNonNull(request.expectedTotal())),
				Objects.requireNonNull(request.shippingAddress()).toAddress());
		OrderDetail order = checkoutService.place(command);
		return ResponseEntity.created(URI.create("/api/v1/orders/" + order.summary().id()))
			.body(mapper.toResponse(order));
	}

	/** UUID del cliente desde el {@code sub} del token; ausente o mal formado → 401 (research R4). */
	private static UUID customerId(Jwt jwt) {
		String subject = jwt.getSubject();
		if (subject == null) {
			throw new OrderTokenException();
		}
		try {
			return UUID.fromString(subject);
		}
		catch (IllegalArgumentException ex) {
			throw new OrderTokenException();
		}
	}

	/** Correo del cliente desde el claim {@code email}; ausente o en blanco → 401 (research R4). */
	private static String customerEmail(Jwt jwt) {
		String email = jwt.getClaimAsString(EMAIL_CLAIM);
		if (email == null || email.isBlank()) {
			throw new OrderTokenException();
		}
		return email;
	}

}
