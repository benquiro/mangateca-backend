package com.mangateca.api.order.web;

import com.mangateca.api.identity.AccountEmails;
import com.mangateca.api.order.application.OrderDetail;
import com.mangateca.api.order.application.OrderNotFoundException;
import com.mangateca.api.order.application.OrderStatusConflictException;
import com.mangateca.api.order.application.checkout.OrderCheckoutService;
import com.mangateca.api.order.application.checkout.PlaceOrderCommand;
import com.mangateca.api.order.application.idempotency.IdempotencyKeyInProgressException;
import com.mangateca.api.order.application.idempotency.IdempotencyKeyReusedException;
import com.mangateca.api.order.application.idempotency.IdempotencyStart;
import com.mangateca.api.order.application.idempotency.InvalidIdempotencyKeyException;
import com.mangateca.api.order.application.idempotency.PaymentFingerprints;
import com.mangateca.api.order.application.idempotency.PaymentIdempotency;
import com.mangateca.api.order.application.lifecycle.OrderCancellationService;
import com.mangateca.api.order.application.payment.OrderPaymentService;
import com.mangateca.api.order.application.payment.PayOrderCommand;
import com.mangateca.api.order.application.query.OrderQueryService;
import com.mangateca.api.order.domain.OrderStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.net.URI;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

/**
 * Órdenes del cliente autenticado. El cliente sale siempre del {@code sub} del token y su correo del claim
 * {@code email}; ninguna ruta ni cuerpo lleva identificadores de cliente (research R4).
 */
@RestController
@RequestMapping("/api/v1/orders")
@Tag(name = "Orders",
		description = "Compra del cliente autenticado (rol `CUSTOMER`): crear la orden a partir del carrito, pagarla con la pasarela, consultar sus órdenes y cancelar una orden pendiente. Una orden nace en `PENDING_PAYMENT` con el stock reservado y 30 minutos para pagarla; vencido el plazo expira (`CANCELLED` con motivo `EXPIRED`) y el stock vuelve. Los precios y títulos quedan fijados al crear la orden.")
@SecurityRequirement(name = "bearerAuth", scopes = "CUSTOMER")
public class OrderController {

	private static final Pattern IDEMPOTENCY_KEY_PATTERN = Pattern.compile("^[\\x21-\\x7E]{1,64}$");

	private final OrderCheckoutService checkoutService;

	private final OrderPaymentService paymentService;

	private final OrderQueryService queryService;

	private final OrderCancellationService cancellationService;

	private final OrderMapper mapper;

	private final PaymentFingerprints fingerprints;

	private final PaymentIdempotency idempotency;

	private final JsonMapper jsonMapper;

	private final AccountEmails accountEmails;

	public OrderController(OrderCheckoutService checkoutService, OrderPaymentService paymentService,
			OrderQueryService queryService, OrderCancellationService cancellationService, OrderMapper mapper,
			PaymentFingerprints fingerprints, PaymentIdempotency idempotency, JsonMapper jsonMapper,
			AccountEmails accountEmails) {
		this.checkoutService = checkoutService;
		this.paymentService = paymentService;
		this.queryService = queryService;
		this.cancellationService = cancellationService;
		this.mapper = mapper;
		this.fingerprints = fingerprints;
		this.idempotency = idempotency;
		this.jsonMapper = jsonMapper;
		this.accountEmails = accountEmails;
	}

	@GetMapping
	@Operation(operationId = "listMyOrders", summary = "Listar mis órdenes (US3)",
			description = "Lista, de forma paginada, las órdenes del cliente autenticado (rol `CUSTOMER`), de la más reciente a la más antigua, con un filtro opcional por estado (`PENDING_PAYMENT`, `PAID`, `SHIPPED`, `DELIVERED`, `CANCELLED`). Cada elemento es un resumen; el detalle de una orden se obtiene con `getMyOrder`. Solo lectura.")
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
		return PageResponse.from(queryService.list(TokenClaims.subject(jwt), status, pageParams.page(), pageParams.size())
			.map(mapper::toResponse));
	}

	@GetMapping("/{orderId}")
	@Operation(operationId = "getMyOrder", summary = "Detalle de una orden propia (US3)",
			description = "Devuelve el detalle de una orden del cliente autenticado (rol `CUSTOMER`): líneas con el título y el precio fijados al crearla, `productsSubtotal`, `shippingCost` (fijado al crearla; `0` en órdenes anteriores a `1.1.0`), `total` (`productsSubtotal + shippingCost`; desde `1.1.0` incluye el envío), dirección de envío, historial de estados, intentos de pago (sin datos del medio de pago), el reembolso si aplica y `shipment` (solo en órdenes `SHIPPED` o `DELIVERED` despachadas desde `1.1.0`, `null` en otro caso). Una orden inexistente o de otro cliente responde 404. Solo lectura.")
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
		return mapper.toResponse(queryService.get(TokenClaims.subject(jwt), orderId));
	}

	@PostMapping("/{orderId}/payments")
	@Operation(operationId = "payOrder", summary = "Inicia el pago de una orden propia pendiente (US1)",
			description = "Registra un intento `PENDING` y responde `202` sin esperar el resultado. El resultado final llega por notificación de la pasarela; el cliente consulta `GET /api/v1/orders/{orderId}` hasta ver la orden `PAID` o el intento `DECLINED`. Orden de comprobación: cabecera y cuerpo -> orden propia -> plazo vencido (la orden expira, 409 `order-status-conflict`) -> estado distinto de `PENDING_PAYMENT` (409 `order-status-conflict`) -> pago en curso (409 `payment-in-progress`) -> pasarela. Medios de pago de prueba: `tok_declined` (rechazo notificado), `tok_timeout` (503), `tok_pending` (nunca se notifica), `tok_duplicate_webhook` (aprobación notificada dos veces); cualquier otro se aprueba.")
	@ApiResponse(responseCode = "202",
			description = "Pago aceptado para su procesamiento; la orden sigue PENDING_PAYMENT con un intento PENDING.",
			headers = @Header(name = "Idempotent-Replayed",
					description = "`true` cuando la respuesta reproduce la de una petición anterior con la misma clave.",
					schema = @Schema(type = "string", allowableValues = "true")),
			content = @Content(mediaType = "application/json",
					schema = @Schema(implementation = OrderDetailResponse.class)))
	@ApiResponse(responseCode = "400",
			description = "Falta Idempotency-Key o tiene formato inválido (invalid-idempotency-key), o el cuerpo/orderId no es válido.",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "Sin token o token inválido",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "403", description = "El usuario no es cliente",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404",
			description = "La orden no existe o es de otro cliente (queda fijada a la clave).",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409",
			description = "order-status-conflict (plazo vencido u orden no pendiente), payment-in-progress (la orden ya tiene un intento pendiente con otra clave; no queda fijada) o idempotency-key-in-progress (la primera petición con esta clave sigue en curso; no queda fijada).",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "422",
			description = "La clave ya se usó con otro contenido (idempotency-key-reused).",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "503",
			description = "La pasarela no responde (payment-gateway-unavailable); sin intento registrado.",
			content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	public ResponseEntity<String> pay(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID orderId,
			@Parameter(name = "Idempotency-Key", in = ParameterIn.HEADER, required = true,
					description = "Clave generada por el cliente para cada intento de pago (se recomienda un UUID). La misma clave con el mismo cuerpo devuelve la primera respuesta sin volver a cobrar; con otro cuerpo, 422. Alcance por cliente; se conserva al menos 24 horas. Un 400, un 503 o un 409 payment-in-progress no quedan fijados: se puede reintentar con la misma clave.",
					schema = @Schema(type = "string", minLength = 1, maxLength = 64,
							pattern = "^[\\x21-\\x7E]{1,64}$")) @RequestHeader(value = "Idempotency-Key",
									required = false) @Nullable String idempotencyKey,
			@Valid @RequestBody PayOrderRequest request, HttpServletRequest httpRequest) {
		if (idempotencyKey == null || !IDEMPOTENCY_KEY_PATTERN.matcher(idempotencyKey).matches()) {
			throw new InvalidIdempotencyKeyException();
		}
		UUID customerId = TokenClaims.subject(jwt);
		String paymentToken = Objects.requireNonNull(request.paymentToken());
		byte[] fingerprint = fingerprints.fingerprint(orderId, paymentToken);
		IdempotencyStart start = idempotency.begin(customerId, idempotencyKey, fingerprint);
		return switch (start) {
			case IdempotencyStart.Replay(int status, String body) -> ResponseEntity.status(status)
				.contentType(HttpStatus.valueOf(status).is2xxSuccessful() ? MediaType.APPLICATION_JSON
						: MediaType.APPLICATION_PROBLEM_JSON)
				.header("Idempotent-Replayed", "true")
				.body(body);
			case IdempotencyStart.Mismatch() -> throw new IdempotencyKeyReusedException();
			case IdempotencyStart.InProgress() -> throw new IdempotencyKeyInProgressException();
			case IdempotencyStart.Proceed() -> executePay(customerId, orderId, paymentToken, idempotencyKey, httpRequest);
		};
	}

	private ResponseEntity<String> executePay(UUID customerId, UUID orderId, String paymentToken, String idempotencyKey,
			HttpServletRequest httpRequest) {
		try {
			OrderDetailResponse detail = mapper
				.toResponse(paymentService.pay(new PayOrderCommand(customerId, orderId, paymentToken, idempotencyKey)));
			String body = jsonMapper.writeValueAsString(detail);
			idempotency.complete(customerId, idempotencyKey, HttpStatus.ACCEPTED.value(), body);
			return ResponseEntity.status(HttpStatus.ACCEPTED).contentType(MediaType.APPLICATION_JSON).body(body);
		}
		catch (OrderNotFoundException | OrderStatusConflictException ex) {
			return recordDefinitiveProblem(customerId, idempotencyKey, httpRequest, ex);
		}
		catch (RuntimeException | Error ex) {
			idempotency.release(customerId, idempotencyKey);
			throw ex;
		}
	}

	private ResponseEntity<String> recordDefinitiveProblem(UUID customerId, String idempotencyKey,
			HttpServletRequest httpRequest, ErrorResponseException ex) {
		ProblemDetail problem = ex.getBody();
		int status = ex.getStatusCode().value();
		if (problem.getTitle() == null) {
			HttpStatus resolved = HttpStatus.resolve(status);
			if (resolved != null) {
				problem.setTitle(resolved.getReasonPhrase());
			}
		}
		if (problem.getInstance() == null) {
			problem.setInstance(URI.create(httpRequest.getRequestURI()));
		}
		String body = jsonMapper.writeValueAsString(problem);
		idempotency.complete(customerId, idempotencyKey, status, body);
		return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(body);
	}

	@PutMapping("/{orderId}/status")
	@Operation(operationId = "cancelMyOrder", summary = "Cancelar una orden propia pendiente (US4)",
			description = "Cancela una orden propia que sigue pendiente de pago (rol `CUSTOMER`); el único estado admitido en el cuerpo es `CANCELLED`. La orden pasa a `CANCELLED` con motivo `CUSTOMER` y el stock reservado vuelve al inventario. Orden de comprobación: cuerpo (400) -> orden propia (404) -> plazo vencido (expira la orden, 409 `order-status-conflict`) -> estado distinto de `PENDING_PAYMENT` (409 `order-status-conflict`): una orden pagada, enviada o ya cancelada no se puede cancelar por esta vía.")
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
		return mapper.toResponse(cancellationService.cancel(TokenClaims.subject(jwt), orderId));
	}

	@PostMapping
	@Operation(operationId = "placeOrder", summary = "Crear la orden desde el carrito (US1)",
			description = "Crea una orden en `PENDING_PAYMENT` a partir del carrito del cliente autenticado (rol `CUSTOMER`), con los títulos, precios y política de envío vigentes (`productsSubtotal`, `shippingCost` y `total`) y la dirección de envío indicada. `expectedTotal` es el total a pagar que el cliente vio en el carrito (productos + envío). Al crearla se reserva el stock de todas las líneas, se vacía el carrito y comienza un plazo de 30 minutos para pagar (`paymentDeadline`); si vence, la orden expira y el stock vuelve. Orden de comprobación: cuerpo (400) -> carrito vacío (409 `cart-empty`) -> alguna línea no comprable (409 `cart-not-purchasable`, con todas las líneas afectadas) -> `expectedTotal` distinto del total vigente con precios, tarifa y umbral al confirmar (409 `order-total-changed`). Un rechazo no crea la orden ni cambia el carrito ni el stock.")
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
		UUID customerId = TokenClaims.subject(jwt);
		PlaceOrderCommand command = new PlaceOrderCommand(customerId,
				TokenClaims.resolveEmail(customerId, accountEmails),
				BigDecimal.valueOf(Objects.requireNonNull(request.expectedTotal())),
				Objects.requireNonNull(request.shippingAddress()).toAddress());
		OrderDetail order = checkoutService.place(command);
		return ResponseEntity.created(URI.create("/api/v1/orders/" + order.summary().id()))
			.body(mapper.toResponse(order));
	}

}
