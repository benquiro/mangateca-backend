package com.mangateca.api.order.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.web.ErrorResponseException;

import com.mangateca.api.catalog.Money;
import com.mangateca.api.catalog.config.CatalogSecurityConfiguration;
import com.mangateca.api.identity.AccountEmails;
import com.mangateca.api.identity.config.IdentitySecurityConfiguration;
import com.mangateca.api.identity.config.JwtKeyConfiguration;
import com.mangateca.api.order.application.OrderDetail;
import com.mangateca.api.order.application.OrderNotFoundException;
import com.mangateca.api.order.application.OrderStatusConflictException;
import com.mangateca.api.order.application.OrderSummary;
import com.mangateca.api.order.application.checkout.CartEmptyException;
import com.mangateca.api.order.application.checkout.CartNotPurchasableException;
import com.mangateca.api.order.application.checkout.OrderCheckoutService;
import com.mangateca.api.order.application.checkout.OrderTotalChangedException;
import com.mangateca.api.order.application.checkout.PlaceOrderCommand;
import com.mangateca.api.order.application.checkout.UnpurchasableLine;
import com.mangateca.api.order.application.checkout.UnpurchasableLine.LineStatus;
import com.mangateca.api.order.application.idempotency.IdempotencyStart;
import com.mangateca.api.order.application.idempotency.PaymentFingerprints;
import com.mangateca.api.order.application.idempotency.PaymentIdempotency;
import com.mangateca.api.order.application.lifecycle.OrderCancellationService;
import com.mangateca.api.order.application.payment.OrderPaymentService;
import com.mangateca.api.order.application.payment.PayOrderCommand;
import com.mangateca.api.order.application.payment.PaymentGatewayUnavailableException;
import com.mangateca.api.order.application.payment.PaymentInProgressException;
import com.mangateca.api.order.application.query.OrderQueryService;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.domain.ShippingAddress;
import com.mangateca.api.platform.security.ProblemDetailsAccessDeniedHandler;
import com.mangateca.api.platform.security.ProblemDetailsAuthenticationEntryPoint;
import com.mangateca.api.platform.security.ProblemDetailsResponseWriter;
import com.mangateca.api.platform.security.SecurityConfiguration;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@WebMvcTest(OrderController.class)
@ActiveProfiles("test")
@Import({ SecurityConfiguration.class, IdentitySecurityConfiguration.class, JwtKeyConfiguration.class,
		ProblemDetailsResponseWriter.class, ProblemDetailsAuthenticationEntryPoint.class,
		ProblemDetailsAccessDeniedHandler.class, CatalogSecurityConfiguration.class, OrderMapperImpl.class,
		OrderPaymentCoordinator.class })
class OrderControllerTests {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final UUID CUSTOMER_ID = UUID.randomUUID();

	private static final UUID ORDER_ID = UUID.randomUUID();

	private static final UUID PRODUCT_ID = UUID.randomUUID();

	private static final String EMAIL = "c@example.com";

	private static final String ORDERS_URI = "/api/v1/orders";

	private static final Instant NOW = Instant.parse("2026-11-11T12:00:00Z");

	private static final String ADDRESS = """
			{"recipient":"Ana Pérez","street":"Av. Siempre Viva 742","additionalInfo":"Depto 5",\
			"commune":"Providencia","region":"Metropolitana","phone":"+56911111111"}""";

	@Autowired
	private MockMvcTester mvc;

	@MockitoBean
	private OrderCheckoutService checkoutService;

	@MockitoBean
	private OrderPaymentService paymentService;

	@MockitoBean
	private OrderQueryService queryService;

	@MockitoBean
	private OrderCancellationService cancellationService;

	@MockitoBean
	private PaymentFingerprints fingerprints;

	@MockitoBean
	private PaymentIdempotency idempotency;

	@MockitoBean
	private AccountEmails accountEmails;

	@BeforeEach
	void setUpIdempotency() {
		given(this.fingerprints.fingerprint(any(), any())).willReturn(new byte[32]);
		given(this.idempotency.begin(any(), any(), any())).willReturn(new IdempotencyStart.Proceed());
		Mockito.lenient().when(this.accountEmails.findEnabledEmailById(CUSTOMER_ID)).thenReturn(Optional.of(EMAIL));
	}

	// --- US1 «Datos de la orden inválidos» ---

	static Stream<Arguments> invalidPlaceBodies() {
		return Stream.of(Arguments.of("sin expectedTotal", "{\"shippingAddress\":" + ADDRESS + "}", "expectedTotal"),
				Arguments.of("expectedTotal negativo", "{\"expectedTotal\":-1,\"shippingAddress\":" + ADDRESS + "}",
						"expectedTotal"),
				Arguments.of("sin shippingAddress", "{\"expectedTotal\":3000}", "shippingAddress"),
				Arguments.of("dirección sin recipient",
						"{\"expectedTotal\":3000,\"shippingAddress\":{\"street\":\"Av. Siempre Viva 742\","
								+ "\"commune\":\"Providencia\",\"region\":\"Metropolitana\",\"phone\":\"+56911111111\"}}",
						"shippingAddress.recipient"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidPlaceBodies")
	@DisplayName("US1 «Datos de la orden inválidos»: responde 400 con errors[field] sin invocar el servicio")
	void shouldRejectInvalidPlaceBody(String label, String body, String field) {
		MvcTestResult result = place(body, customer());

		assertValidationError(result, field);
		Mockito.verifyNoInteractions(this.checkoutService);
	}

	@Test
	@DisplayName("FR-007: un campo de la dirección más largo que su máximo responde 400 con el campo")
	void shouldRejectTooLongAddressField() {
		String body = "{\"expectedTotal\":3000,\"shippingAddress\":" + ADDRESS.replace("\"Providencia\"",
				"\"" + "x".repeat(ShippingAddress.MAX_COMMUNE + 1) + "\"") + "}";

		MvcTestResult result = place(body, customer());

		assertValidationError(result, "shippingAddress.commune");
		Mockito.verifyNoInteractions(this.checkoutService);
	}

	// --- VI.4: flujo feliz ---

	@Test
	@DisplayName("VI.4 / FR-001: crear responde 201 con Location y el detalle; el servicio recibe sub, email y el comando")
	void shouldPlaceOrderForTokenSubject() {
		given(this.checkoutService.place(any())).willReturn(detail());

		MvcTestResult result = place("{\"expectedTotal\":2100,\"shippingAddress\":" + ADDRESS + "}", customer());

		assertThat(result).hasStatus(201);
		assertThat(result.getResponse().getHeader(HttpHeaders.LOCATION)).isEqualTo(ORDERS_URI + "/" + ORDER_ID);
		JsonNode order = json(result);
		assertThat(order.path("id").asString()).isEqualTo(ORDER_ID.toString());
		assertThat(order.path("status").asString()).isEqualTo("PENDING_PAYMENT");
		assertThat(order.has("cancellationReason")).isTrue();
		assertThat(order.path("cancellationReason").isNull()).isTrue();
		assertThat(order.path("total").asLong()).isEqualTo(2100);
		assertThat(order.path("totalQuantity").asInt()).isEqualTo(2);
		assertThat(order.path("shippingAddress").path("recipient").asString()).isEqualTo("Ana Pérez");
		JsonNode line = order.path("lines").get(0);
		assertThat(line.path("productId").asString()).isEqualTo(PRODUCT_ID.toString());
		assertThat(line.path("title").asString()).isEqualTo("One Piece Vol. 1");
		assertThat(line.path("unitPrice").asLong()).isEqualTo(1050);
		assertThat(line.path("quantity").asInt()).isEqualTo(2);
		assertThat(line.path("subtotal").asLong()).isEqualTo(2100);
		assertThat(order.path("statusHistory")).hasSize(1);
		assertThat(order.path("paymentAttempts")).isEmpty();

		ArgumentCaptor<PlaceOrderCommand> command = ArgumentCaptor.forClass(PlaceOrderCommand.class);
		Mockito.verify(this.checkoutService).place(command.capture());
		assertThat(command.getValue().customerId()).isEqualTo(CUSTOMER_ID);
		assertThat(command.getValue().customerEmail()).isEqualTo(EMAIL);
		assertThat(command.getValue().expectedTotal()).isEqualTo(Money.clp(2100));
		assertThat(command.getValue().address()).isEqualTo(new ShippingAddress("Ana Pérez", "Av. Siempre Viva 742",
				"Depto 5", "Providencia", "Metropolitana", "+56911111111"));
	}

	// --- FR-024: token ---

	static Stream<Arguments> invalidTokens() {
		return Stream.of(
				Arguments.of("sub no UUID",
						jwt().jwt(j -> j.subject("no-es-uuid"))
							.authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"))),
				Arguments.of("cuenta inexistente en AccountEmails",
						jwt().jwt(j -> j.subject(UUID.randomUUID().toString()))
							.authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"))));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidTokens")
	@DisplayName("FR-024 / research R4: sub que no es UUID o token sin email responde 401 sin invocar el servicio")
	void shouldRejectInvalidToken(String label, JwtRequestPostProcessor token) {
		MvcTestResult result = place("{\"expectedTotal\":2100,\"shippingAddress\":" + ADDRESS + "}", token);

		assertThat(result).hasStatus(401);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		assertThat(json(result).path("type").asString()).isEqualTo("about:blank");
		Mockito.verifyNoInteractions(this.checkoutService);
	}

	// --- FR-002, FR-005: conflictos ---

	static Stream<Arguments> conflicts() {
		return Stream.of(Arguments.of(new CartEmptyException(), "urn:mangateca:problem:cart-empty"),
				Arguments.of(
						new CartNotPurchasableException(
								List.of(new UnpurchasableLine(PRODUCT_ID, LineStatus.OUT_OF_STOCK))),
						"urn:mangateca:problem:cart-not-purchasable"),
				Arguments.of(new OrderTotalChangedException(), "urn:mangateca:problem:order-total-changed"));
	}

	@ParameterizedTest(name = "{1}")
	@MethodSource("conflicts")
	@DisplayName("FR-002 / FR-005: los rechazos del servicio responden 409 con su type")
	void shouldMapConflicts(ErrorResponseException exception, String type) {
		given(this.checkoutService.place(any())).willThrow(exception);

		MvcTestResult result = place("{\"expectedTotal\":2100,\"shippingAddress\":" + ADDRESS + "}", customer());

		assertThat(result).hasStatus(409);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		JsonNode problem = json(result);
		assertThat(problem.path("type").asString()).isEqualTo(type);
		if (exception instanceof CartNotPurchasableException) {
			assertThat(problem.path("lines")).hasSize(1);
			assertThat(problem.path("lines").get(0).path("productId").asString()).isEqualTo(PRODUCT_ID.toString());
			assertThat(problem.path("lines").get(0).path("status").asString()).isEqualTo("OUT_OF_STOCK");
		}
	}

	// --- US2: pagar (T035) ---

	static Stream<Arguments> invalidPayBodies() {
		return Stream.of(Arguments.of("sin paymentToken", "{}"),
				Arguments.of("paymentToken en blanco", "{\"paymentToken\":\"   \"}"),
				Arguments.of("paymentToken de 101 caracteres", "{\"paymentToken\":\"" + "t".repeat(101) + "\"}"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidPayBodies")
	@DisplayName("FR-008: un paymentToken ausente, en blanco o de más de 100 caracteres responde 400 sin invocar el servicio")
	void shouldRejectInvalidPayBody(String label, String body) {
		MvcTestResult result = pay(ORDER_ID.toString(), body);

		assertValidationError(result, "paymentToken");
		Mockito.verifyNoInteractions(this.paymentService);
	}

	@Test
	@DisplayName("FR-026: pagar con un orderId mal formado responde 400 sin invocar el servicio")
	void shouldRejectMalformedOrderIdOnPay() {
		MvcTestResult result = pay("no-es-uuid", "{\"paymentToken\":\"tok_visa\"}");

		assertValidationError(result, "orderId");
		Mockito.verifyNoInteractions(this.paymentService);
	}

	@Test
	@DisplayName("VI.4 / FR-008: pagar responde 200 con el detalle; el servicio recibe sub, orderId y el token, que no se devuelve")
	void shouldPayOrderForTokenSubject() throws Exception {
		given(this.paymentService.pay(any())).willReturn(detail());

		MvcTestResult result = pay(ORDER_ID.toString(), "{\"paymentToken\":\"tok_visa\"}");

		assertThat(result).hasStatus(202);
		assertThat(json(result).path("id").asString()).isEqualTo(ORDER_ID.toString());
		assertThat(result.getResponse().getContentAsString()).doesNotContain("paymentToken").doesNotContain("tok_visa");
		ArgumentCaptor<PayOrderCommand> command = ArgumentCaptor.forClass(PayOrderCommand.class);
		Mockito.verify(this.paymentService).pay(command.capture());
		assertThat(command.getValue().customerId()).isEqualTo(CUSTOMER_ID);
		assertThat(command.getValue().orderId()).isEqualTo(ORDER_ID);
		assertThat(command.getValue().paymentToken()).isEqualTo("tok_visa");
		assertThat(command.getValue().idempotencyKey()).isEqualTo("idem-test-1");
	}

	static Stream<Arguments> payFailures() {
		return Stream.of(
				Arguments.of(new PaymentInProgressException(), 409, "urn:mangateca:problem:payment-in-progress"),
				Arguments.of(new OrderStatusConflictException(), 409, "urn:mangateca:problem:order-status-conflict"),
				Arguments.of(new PaymentGatewayUnavailableException(), 503,
						"urn:mangateca:problem:payment-gateway-unavailable"),
				Arguments.of(new OrderNotFoundException(), 404, "about:blank"));
	}

	@ParameterizedTest(name = "{2}")
	@MethodSource("payFailures")
	@DisplayName("FR-009 / FR-011 / FR-012 / FR-025: los rechazos del pago responden con su estado y type")
	void shouldMapPayFailures(ErrorResponseException exception, int status, String type) throws Exception {
		given(this.paymentService.pay(any())).willThrow(exception);

		MvcTestResult result = pay(ORDER_ID.toString(), "{\"paymentToken\":\"tok_visa\"}");

		assertThat(result).hasStatus(status);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		assertThat(json(result).path("type").asString()).isEqualTo(type);
		assertThat(result.getResponse().getContentAsString()).doesNotContain("tok_visa");
		if (status == 404 || "urn:mangateca:problem:order-status-conflict".equals(type)) {
			Mockito.verify(this.idempotency).complete(CUSTOMER_ID, "idem-test-1", status,
					result.getResponse().getContentAsString());
		}
		else {
			Mockito.verify(this.idempotency).release(CUSTOMER_ID, "idem-test-1");
		}
	}

	@Test
	@DisplayName("US2: pagar sin Idempotency-Key responde 400 invalid-idempotency-key sin invocar servicio ni idempotencia")
	void shouldRejectMissingIdempotencyKey() {
		MvcTestResult result = this.mvc.post()
			.uri(ORDERS_URI + "/" + ORDER_ID + "/payments")
			.with(customer())
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"paymentToken\":\"tok_visa\"}")
			.exchange();

		assertThat(result).hasStatus(400);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		assertThat(json(result).path("type").asString()).isEqualTo("urn:mangateca:problem:invalid-idempotency-key");
		Mockito.verifyNoInteractions(this.paymentService, this.idempotency);
	}

	@ParameterizedTest(name = "[{0}]")
	@ValueSource(strings = { "", " ", "tiene espacio", "\t", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa" })
	@DisplayName("US2: un Idempotency-Key inválido responde 400 invalid-idempotency-key sin invocar servicio ni idempotencia")
	void shouldRejectInvalidIdempotencyKey(String key) {
		MvcTestResult result = this.mvc.post()
			.uri(ORDERS_URI + "/" + ORDER_ID + "/payments")
			.with(customer())
			.header("Idempotency-Key", key)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"paymentToken\":\"tok_visa\"}")
			.exchange();

		assertThat(result).hasStatus(400);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		assertThat(json(result).path("type").asString()).isEqualTo("urn:mangateca:problem:invalid-idempotency-key");
		Mockito.verifyNoInteractions(this.paymentService, this.idempotency);
	}

	@Test
	@DisplayName("US2: Replay 202 devuelve la respuesta guardada y cabecera Idempotent-Replayed: true sin invocar paymentService")
	void shouldReplayCachedAcceptedResponse() throws Exception {
		String cached = "{\"id\":\"" + ORDER_ID + "\"}";
		given(this.idempotency.begin(any(), any(), any())).willReturn(new IdempotencyStart.Replay(202, cached));

		MvcTestResult result = pay(ORDER_ID.toString(), "{\"paymentToken\":\"tok_visa\"}");

		assertThat(result).hasStatus(202);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_JSON);
		assertThat(result).hasHeader("Idempotent-Replayed", "true");
		assertThat(result.getResponse().getContentAsString()).isEqualTo(cached);
		Mockito.verifyNoInteractions(this.paymentService);
	}

	@Test
	@DisplayName("US2: Replay 409 devuelve application/problem+json guardado y cabecera Idempotent-Replayed: true")
	void shouldReplayCachedProblemResponse() throws Exception {
		String cached = "{\"type\":\"urn:mangateca:problem:order-status-conflict\",\"status\":409}";
		given(this.idempotency.begin(any(), any(), any())).willReturn(new IdempotencyStart.Replay(409, cached));

		MvcTestResult result = pay(ORDER_ID.toString(), "{\"paymentToken\":\"tok_visa\"}");

		assertThat(result).hasStatus(409);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		assertThat(result).hasHeader("Idempotent-Replayed", "true");
		assertThat(result.getResponse().getContentAsString()).isEqualTo(cached);
		Mockito.verifyNoInteractions(this.paymentService);
	}

	@Test
	@DisplayName("US2: Mismatch responde 422 idempotency-key-reused sin invocar paymentService")
	void shouldRejectMismatchedIdempotencyKey() {
		given(this.idempotency.begin(any(), any(), any())).willReturn(new IdempotencyStart.Mismatch());

		MvcTestResult result = pay(ORDER_ID.toString(), "{\"paymentToken\":\"tok_visa\"}");

		assertThat(result).hasStatus(422);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		assertThat(json(result).path("type").asString()).isEqualTo("urn:mangateca:problem:idempotency-key-reused");
		Mockito.verifyNoInteractions(this.paymentService);
	}

	@Test
	@DisplayName("US2: InProgress responde 409 idempotency-key-in-progress sin invocar paymentService")
	void shouldRejectConcurrentInProgressIdempotencyKey() {
		given(this.idempotency.begin(any(), any(), any())).willReturn(new IdempotencyStart.InProgress());

		MvcTestResult result = pay(ORDER_ID.toString(), "{\"paymentToken\":\"tok_visa\"}");

		assertThat(result).hasStatus(409);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		assertThat(json(result).path("type").asString())
			.isEqualTo("urn:mangateca:problem:idempotency-key-in-progress");
		Mockito.verifyNoInteractions(this.paymentService);
	}

	// --- US3: historial (T044) ---

	@Test
	@DisplayName("VI.4 / FR-018: listar responde 200 {content, page}; el servicio recibe sub, sin filtro, página 0 y tamaño 20")
	void shouldListOrdersWithDefaults() {
		OrderSummary summary = detail().summary();
		given(this.queryService.list(any(), any(), anyInt(), anyInt()))
			.willReturn(new PageImpl<>(List.of(summary), PageRequest.of(0, 20), 1));

		MvcTestResult result = this.mvc.get().uri(ORDERS_URI).with(customer()).exchange();

		assertThat(result).hasStatus(200);
		JsonNode page = json(result);
		JsonNode item = page.path("content").get(0);
		assertThat(item.path("id").asString()).isEqualTo(ORDER_ID.toString());
		assertThat(item.path("status").asString()).isEqualTo("PENDING_PAYMENT");
		assertThat(item.path("total").asLong()).isEqualTo(2100);
		assertThat(item.path("totalQuantity").asInt()).isEqualTo(2);
		assertThat(item.has("createdAt")).isTrue();
		assertThat(item.has("customerId")).isFalse();
		assertThat(item.has("customerEmail")).isFalse();
		assertThat(page.path("page").path("totalElements").asLong()).isEqualTo(1);
		assertThat(page.path("page").path("size").asInt()).isEqualTo(20);
		assertThat(page.path("page").path("number").asInt()).isZero();
		Mockito.verify(this.queryService).list(CUSTOMER_ID, null, 0, 20);
	}

	@Test
	@DisplayName("FR-018: el filtro de estado y la página llegan al servicio")
	void shouldPassStatusFilterAndPage() {
		given(this.queryService.list(any(), any(), anyInt(), anyInt()))
			.willReturn(new PageImpl<>(List.of(), PageRequest.of(1, 5), 0));

		MvcTestResult result = this.mvc.get()
			.uri(ORDERS_URI + "?status=PAID&page=1&size=5")
			.with(customer())
			.exchange();

		assertThat(result).hasStatus(200);
		Mockito.verify(this.queryService).list(CUSTOMER_ID, OrderStatus.PAID, 1, 5);
	}

	static Stream<Arguments> invalidListQueries() {
		return Stream.of(Arguments.of("estado desconocido", "?status=FOO", "status"),
				Arguments.of("size 101", "?size=101", "size"), Arguments.of("page -1", "?page=-1", "page"),
				Arguments.of("page 501", "?page=501", "page"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidListQueries")
	@DisplayName("Edge Cases / FR-018: un filtro o una página inválidos responden 400 con su campo sin invocar el servicio")
	void shouldRejectInvalidListQuery(String label, String query, String field) {
		MvcTestResult result = this.mvc.get().uri(ORDERS_URI + query).with(customer()).exchange();

		assertValidationError(result, field);
		Mockito.verifyNoInteractions(this.queryService);
	}

	@Test
	@DisplayName("VI.4 / FR-019: el detalle de una orden propia responde 200; el servicio recibe sub y orderId")
	void shouldGetOrderDetail() {
		given(this.queryService.get(CUSTOMER_ID, ORDER_ID)).willReturn(detail());

		MvcTestResult result = this.mvc.get().uri(ORDERS_URI + "/" + ORDER_ID).with(customer()).exchange();

		assertThat(result).hasStatus(200);
		JsonNode order = json(result);
		assertThat(order.path("id").asString()).isEqualTo(ORDER_ID.toString());
		assertThat(order.path("lines")).hasSize(1);
		assertThat(order.path("statusHistory")).hasSize(1);
	}

	@Test
	@DisplayName("Edge Cases: el detalle con un orderId mal formado responde 400 sin invocar el servicio")
	void shouldRejectMalformedOrderIdOnGet() {
		MvcTestResult result = this.mvc.get().uri(ORDERS_URI + "/no-es-uuid").with(customer()).exchange();

		assertValidationError(result, "orderId");
		Mockito.verifyNoInteractions(this.queryService);
	}

	@Test
	@DisplayName("FR-025: el detalle de una orden inexistente o ajena responde 404")
	void shouldReturnNotFoundForMissingOrder() {
		given(this.queryService.get(any(), any())).willThrow(new OrderNotFoundException());

		MvcTestResult result = this.mvc.get().uri(ORDERS_URI + "/" + ORDER_ID).with(customer()).exchange();

		assertThat(result).hasStatus(404);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
	}

	// --- US4: cancelar (T052) ---

	static Stream<Arguments> invalidCancelBodies() {
		return Stream.of(Arguments.of("status PAID", "{\"status\":\"PAID\"}"),
				Arguments.of("status desconocido", "{\"status\":\"FOO\"}"), Arguments.of("sin status", "{}"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidCancelBodies")
	@DisplayName("FR-013: un status distinto de CANCELLED, desconocido o ausente responde 400 con errors[field=status] sin invocar el servicio")
	void shouldRejectInvalidCancelBody(String label, String body) {
		MvcTestResult result = cancel(ORDER_ID.toString(), body);

		assertValidationError(result, "status");
		Mockito.verifyNoInteractions(this.cancellationService);
	}

	@Test
	@DisplayName("FR-026: cancelar con un orderId mal formado responde 400 sin invocar el servicio")
	void shouldRejectMalformedOrderIdOnCancel() {
		MvcTestResult result = cancel("no-es-uuid", "{\"status\":\"CANCELLED\"}");

		assertValidationError(result, "orderId");
		Mockito.verifyNoInteractions(this.cancellationService);
	}

	@Test
	@DisplayName("VI.4 / FR-013: cancelar responde 200 con el detalle; el servicio recibe sub y orderId")
	void shouldCancelOrderForTokenSubject() {
		given(this.cancellationService.cancel(CUSTOMER_ID, ORDER_ID)).willReturn(detail());

		MvcTestResult result = cancel(ORDER_ID.toString(), "{\"status\":\"CANCELLED\"}");

		assertThat(result).hasStatus(200);
		assertThat(json(result).path("id").asString()).isEqualTo(ORDER_ID.toString());
		Mockito.verify(this.cancellationService).cancel(CUSTOMER_ID, ORDER_ID);
	}

	static Stream<Arguments> cancelFailures() {
		return Stream.of(Arguments.of(new OrderStatusConflictException(), 409, "urn:mangateca:problem:order-status-conflict"),
				Arguments.of(new OrderNotFoundException(), 404, "about:blank"));
	}

	@ParameterizedTest(name = "{2}")
	@MethodSource("cancelFailures")
	@DisplayName("FR-013 / FR-025: los rechazos de la cancelación responden con su estado y type")
	void shouldMapCancelFailures(ErrorResponseException exception, int status, String type) {
		given(this.cancellationService.cancel(any(), any())).willThrow(exception);

		MvcTestResult result = cancel(ORDER_ID.toString(), "{\"status\":\"CANCELLED\"}");

		assertThat(result).hasStatus(status);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		assertThat(json(result).path("type").asString()).isEqualTo(type);
	}

	// --- helpers ---

	private MvcTestResult cancel(String orderId, String body) {
		return this.mvc.put()
			.uri(ORDERS_URI + "/" + orderId + "/status")
			.with(customer())
			.contentType(MediaType.APPLICATION_JSON)
			.content(body)
			.exchange();
	}

	private MvcTestResult pay(String orderId, String body) {
		return this.mvc.post()
			.uri(ORDERS_URI + "/" + orderId + "/payments")
			.with(customer())
			.header("Idempotency-Key", "idem-test-1")
			.contentType(MediaType.APPLICATION_JSON)
			.content(body)
			.exchange();
	}

	private MvcTestResult place(String body, JwtRequestPostProcessor token) {
		return this.mvc.post()
			.uri(ORDERS_URI)
			.with(token)
			.contentType(MediaType.APPLICATION_JSON)
			.content(body)
			.exchange();
	}

	private static JwtRequestPostProcessor customer() {
		return jwt().jwt(j -> j.subject(CUSTOMER_ID.toString()))
			.authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"));
	}

	/** Orden PENDING_PAYMENT de P 1050 × 2 (subtotal 2100, envío 0, total 2100). */
	private static OrderDetail detail() {
		Money total = Money.clp(2100);
		OrderSummary summary = new OrderSummary(ORDER_ID, NOW, OrderStatus.PENDING_PAYMENT, total, Money.zero(),
				total, 2, CUSTOMER_ID, EMAIL);
		return new OrderDetail(summary, null, NOW.plusSeconds(1800),
				new ShippingAddress("Ana Pérez", "Av. Siempre Viva 742", "Depto 5", "Providencia", "Metropolitana",
						"+56911111111"),
				List.of(new OrderDetail.Line(UUID.randomUUID(), PRODUCT_ID, "One Piece Vol. 1", Money.clp(1050), 2, total)),
				List.of(new OrderDetail.StatusChange(OrderStatus.PENDING_PAYMENT, null, NOW, null, null)), List.of(),
				null, null, List.of());
	}

	private static void assertValidationError(MvcTestResult result, String field) {
		assertThat(result).hasStatus(400);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		List<String> fields = new ArrayList<>();
		for (JsonNode error : json(result).path("errors")) {
			fields.add(error.path("field").asString());
		}
		assertThat(fields).as("errors[].field").contains(field);
	}

	private static JsonNode json(MvcTestResult result) {
		return MAPPER.readTree(result.getResponse().getContentAsByteArray());
	}

}
