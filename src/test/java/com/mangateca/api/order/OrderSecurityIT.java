package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.ADMIN_ORDERS_URI;
import static com.mangateca.api.order.support.OrderClient.ORDERS_URI;
import static com.mangateca.api.order.support.OrderClient.json;
import static com.mangateca.api.order.support.OrderClient.validAddress;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.mangateca.api.ProblemDetailsAssertions;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.application.PaymentGateway;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import tools.jackson.databind.JsonNode;

/**
 * US7: nadie más ve ni toca las órdenes de un cliente; invitados → 401 y rol equivocado → 403, también con cuerpo
 * inválido (FR-024, FR-025; SC-005; Constitución V).
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class OrderSecurityIT {

	private static final String EMAIL_A = "a@example.com";

	private static final String EMAIL_B = "b@example.com";

	private static final String VALID_PLACE_BODY = "{\"expectedTotal\":1000,\"shippingAddress\":" + validAddress()
			+ "}";

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MutableClock mutableClock;

	@MockitoSpyBean
	private PaymentGateway gateway;

	private OrderClient client;

	private OrderTestData orders;

	private UUID customerA;

	private String tokenB;

	private String adminToken;

	private String customerToken;

	private UUID product;

	@BeforeEach
	void setUp() {
		this.mutableClock.set(Instant.now());
		this.client = new OrderClient(this.restClient);
		this.orders = new OrderTestData(this.jdbc);
		CatalogTestData catalog = new CatalogTestData(this.jdbc);
		this.orders.clear();
		new CartTestData(this.jdbc).clear();
		catalog.clear();
		this.customerA = UUID.randomUUID();
		this.tokenB = this.tokens.token(UUID.randomUUID().toString(), List.of("CUSTOMER"), EMAIL_B);
		this.customerToken = this.tokenB;
		this.adminToken = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "admin@example.com");
		this.product = CartTestData.publishedProduct(catalog, new InventoryTestData(this.jdbc), "P " + UUID.randomUUID(),
				1000, 10);
	}

	// --- «Un cliente no accede a órdenes de otro» ---

	static Stream<Arguments> foreignOperations() {
		return Stream.of(Arguments.of("consultar", operation((client, id, token) -> client.get(id, token))),
				Arguments.of("pagar", operation((client, id, token) -> client.pay(id, "tok_visa", token))),
				Arguments.of("cancelar", operation((client, id, token) -> client.cancel(id, token))));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("foreignOperations")
	@DisplayName("US7 escenario: Un cliente no accede a órdenes de otro → 404 idéntico al de una orden inexistente; la orden no cambia y la pasarela no se invoca")
	void shouldHideOtherCustomersOrder(String label, ForeignOperation operation) {
		UUID orderOfA = pendingOrderOf(this.customerA, EMAIL_A);
		UUID missing = UUID.randomUUID();

		EntityExchangeResult<String> foreign = operation.call(this.client, orderOfA, this.tokenB);
		EntityExchangeResult<String> nonexistent = operation.call(this.client, missing, this.tokenB);

		assertThat(foreign.getStatus().value()).isEqualTo(404);
		assertThat(nonexistent.getStatus().value()).isEqualTo(404);
		assertThat(foreign.getResponseHeaders().getContentType()).isNotNull()
			.satisfies(type -> assertThat(type.isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)).isTrue());
		assertThat(ProblemDetailsAssertions
			.withoutRequestId(String.valueOf(foreign.getResponseBody()).replace(orderOfA.toString(), missing.toString())))
			.isEqualTo(ProblemDetailsAssertions.withoutRequestId(nonexistent.getResponseBody()));
		assertThat(this.orders.status(orderOfA)).isEqualTo("PENDING_PAYMENT");
		assertThat(this.orders.cancellationReason(orderOfA)).isNull();
		assertThat(this.orders.attempts(orderOfA)).isEmpty();
		verify(this.gateway, never()).charge(any(), any(), any());
	}

	@Test
	@DisplayName("US7 escenario: El listado de un cliente no incluye órdenes de otro")
	void shouldListOnlyOwnOrders() {
		UUID customerB = UUID.randomUUID();
		String tokenOfB = this.tokens.token(customerB.toString(), List.of("CUSTOMER"), EMAIL_B);
		pendingOrderOf(this.customerA, EMAIL_A);
		pendingOrderOf(this.customerA, EMAIL_A);
		UUID orderOfB = pendingOrderOf(customerB, EMAIL_B);

		EntityExchangeResult<String> result = this.client.list("", tokenOfB);

		assertThat(result.getStatus().value()).isEqualTo(200);
		List<String> ids = new ArrayList<>();
		for (JsonNode item : json(result).path("content")) {
			ids.add(item.path("id").asString());
		}
		assertThat(ids).containsExactly(orderOfB.toString());
		assertThat(json(result).path("page").path("totalElements").asLong()).isEqualTo(1);
	}

	// --- «Invitado intenta operar órdenes» ---

	static Stream<Arguments> guestRequests() {
		UUID orderId = UUID.randomUUID();
		return Stream.of(Arguments.of("crear una orden", HttpMethod.POST, ORDERS_URI, VALID_PLACE_BODY),
				Arguments.of("listar sus órdenes", HttpMethod.GET, ORDERS_URI, null),
				Arguments.of("pagar una orden", HttpMethod.POST, ORDERS_URI + "/" + orderId + "/payments",
						"{\"paymentToken\":\"tok_visa\"}"),
				Arguments.of("listar las órdenes como administrador", HttpMethod.GET, ADMIN_ORDERS_URI, null));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("guestRequests")
	@DisplayName("US7 escenario: Invitado intenta operar órdenes → 401 ProblemDetail")
	void shouldRejectGuest(String label, HttpMethod method, String uri, @Nullable String body) {
		EntityExchangeResult<String> result = this.client.exchange(method, uri, body, null);

		assertThat(result.getStatus().value()).isEqualTo(401);
		assertProblem(result, 401);
		assertThat(this.orders.countOrders()).isZero();
	}

	// --- «Rol equivocado» (y el resto de 403 de FR-024) ---

	static Stream<Arguments> wrongRoleRequests() {
		UUID orderId = UUID.randomUUID();
		String status = ORDERS_URI + "/" + orderId + "/status";
		return Stream.of(Arguments.of("ADMIN crea una orden con cuerpo válido", Role.ADMIN, HttpMethod.POST, ORDERS_URI,
				VALID_PLACE_BODY),
				Arguments.of("ADMIN crea una orden con cuerpo inválido", Role.ADMIN, HttpMethod.POST, ORDERS_URI, "{}"),
				Arguments.of("ADMIN paga una orden con cuerpo válido", Role.ADMIN, HttpMethod.POST,
						ORDERS_URI + "/" + orderId + "/payments", "{\"paymentToken\":\"tok_visa\"}"),
				Arguments.of("CUSTOMER lista las órdenes como administrador", Role.CUSTOMER, HttpMethod.GET,
						ADMIN_ORDERS_URI, null),
				Arguments.of("CUSTOMER cambia el estado de una orden con cuerpo inválido", Role.CUSTOMER, HttpMethod.PUT,
						ADMIN_ORDERS_URI + "/" + orderId + "/status", "{}"),
				Arguments.of("FR-024: ADMIN lista órdenes de cliente", Role.ADMIN, HttpMethod.GET, ORDERS_URI, null),
				Arguments.of("FR-024: ADMIN consulta una orden de cliente", Role.ADMIN, HttpMethod.GET,
						ORDERS_URI + "/" + orderId, null),
				Arguments.of("FR-024: ADMIN cancela una orden de cliente", Role.ADMIN, HttpMethod.PUT, status,
						"{\"status\":\"CANCELLED\"}"),
				Arguments.of("FR-024: CUSTOMER consulta una orden como administrador", Role.CUSTOMER, HttpMethod.GET,
						ADMIN_ORDERS_URI + "/" + orderId, null));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("wrongRoleRequests")
	@DisplayName("US7 escenario: Rol equivocado → 403 ProblemDetail, nunca 400")
	void shouldRejectWrongRole(String label, Role role, HttpMethod method, String uri, @Nullable String body) {
		String token = role == Role.ADMIN ? this.adminToken : this.customerToken;

		EntityExchangeResult<String> result = this.client.exchange(method, uri, body, token);

		assertThat(result.getStatus().value()).isEqualTo(403);
		assertProblem(result, 403);
		assertThat(this.orders.countOrders()).isZero();
		verify(this.gateway, never()).charge(any(), any(), any());
	}

	// --- helpers ---

	enum Role {

		ADMIN, CUSTOMER

	}

	@FunctionalInterface
	interface ForeignOperation {

		EntityExchangeResult<String> call(OrderClient client, UUID orderId, String token);

	}

	private static ForeignOperation operation(ForeignOperation operation) {
		return operation;
	}

	/** Orden PENDING_PAYMENT insertada por JDBC (no descuenta stock; aquí no se afirma el stock). */
	private UUID pendingOrderOf(UUID customerId, String email) {
		return this.orders.order(customerId, email, OrderStatus.PENDING_PAYMENT, this.mutableClock.instant(),
				Map.of(this.product, 1), Map.of(this.product, 1000L));
	}

	private static void assertProblem(EntityExchangeResult<String> result, int status) {
		assertThat(result.getResponseHeaders().getContentType()).isNotNull()
			.satisfies(type -> assertThat(type.isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)).isTrue());
		assertThat(json(result).path("status").asInt()).isEqualTo(status);
	}

}
