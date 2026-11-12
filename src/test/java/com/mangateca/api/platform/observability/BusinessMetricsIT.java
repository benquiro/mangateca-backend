package com.mangateca.api.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.identity.domain.UserRepository;
import com.mangateca.api.identity.support.IdentityTestClient;
import com.mangateca.api.identity.support.IdentityTestClient.Session;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.application.OrderExpirationService;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;

/** Feature 016 US3: metricas de negocio y cardinalidad acotada de las HTTP (lee el MeterRegistry). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
class BusinessMetricsIT {

	private static final String EMAIL = "cliente@example.com";

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MeterRegistry registry;

	@Autowired
	private MutableClock clock;

	@Autowired
	private OrderExpirationService expirationService;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private TransactionTemplate transactionTemplate;

	private OrderClient client;

	private OrderTestData orders;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private CartTestData carts;

	private UUID customerId;

	private String token;

	private String adminToken;

	@BeforeEach
	void setUp() {
		this.clock.set(Instant.now());
		this.client = new OrderClient(this.restClient);
		this.orders = new OrderTestData(this.jdbc);
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		this.carts = new CartTestData(this.jdbc);
		this.orders.clear();
		this.carts.clear();
		this.catalog.clear();
		this.customerId = UUID.randomUUID();
		this.token = this.tokens.token(this.customerId.toString(), List.of("CUSTOMER"), EMAIL);
		this.adminToken = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "admin@example.com");
	}

	private double count(String name, String... tags) {
		Counter counter = this.registry.find(name).tags(tags).counter();
		assertThat(counter).as("serie %s %s", name, List.of(tags)).isNotNull();
		return counter.count();
	}

	private UUID published(long price, int stock) {
		return CartTestData.publishedProduct(this.catalog, this.inventory, "P " + UUID.randomUUID(), price, stock);
	}

	private UUID pendingOrder(UUID product, int quantity, long price) {
		return this.orders.order(this.customerId, EMAIL, OrderStatus.PENDING_PAYMENT, this.clock.instant(),
				java.util.Map.of(product, quantity), java.util.Map.of(product, price));
	}

	@Test
	@DisplayName("US3-1 / FR-018: al arrancar existen con valor 0 las series de cada outcome y cada reason")
	void shouldRegisterSeriesAtStartup() {
		for (String outcome : new String[] { "approved", "declined" }) {
			assertThat(this.registry.find("mangateca.payments").tag("outcome", outcome).counter()).isNotNull();
		}
		for (String reason : new String[] { "customer", "expired", "admin" }) {
			assertThat(this.registry.find("mangateca.orders.cancelled").tag("reason", reason).counter())
				.isNotNull();
		}
		assertThat(this.registry.find("mangateca.orders.placed").counter()).isNotNull();
		assertThat(this.registry.find("mangateca.auth.login.failures").counter()).isNotNull();
		assertThat(this.registry.find("mangateca.auth.lockouts").counter()).isNotNull();
	}

	@Test
	@DisplayName("US3-2: crear una orden y pagarla suma orders.created y payments{approved}")
	void shouldCountCreatedOrderAndApprovedPayment() {
		UUID product = published(1000, 5);
		UUID cartId = this.carts.cart(this.customerId);
		this.carts.line(cartId, product, 2, 1);
		double created = count("mangateca.orders.placed");
		double approved = count("mangateca.payments", "outcome", "approved");

		EntityExchangeResult<String> placed = this.client.place(2000, OrderClient.validAddress(), this.token);
		UUID orderId = UUID.fromString(OrderClient.json(placed).path("id").asString());
		EntityExchangeResult<String> paid = this.client.pay(orderId, "tok_visa", this.token);

		assertThat(placed.getStatus().value()).isEqualTo(201);
		assertThat(paid.getStatus().value()).isEqualTo(200);
		assertThat(count("mangateca.orders.placed")).isEqualTo(created + 1);
		assertThat(count("mangateca.payments", "outcome", "approved")).isEqualTo(approved + 1);
	}

	@Test
	@DisplayName("US3-3: un pago rechazado suma payments{declined}")
	void shouldCountDeclinedPayment() {
		UUID orderId = pendingOrder(published(1000, 5), 1, 1000);
		double declined = count("mangateca.payments", "outcome", "declined");

		EntityExchangeResult<String> result = this.client.pay(orderId, "tok_declined", this.token);

		assertThat(result.getStatus().value()).isEqualTo(409);
		assertThat(count("mangateca.payments", "outcome", "declined")).isEqualTo(declined + 1);
	}

	@Test
	@DisplayName("US3-4: la cancelacion cuenta por motivo: cliente, vencimiento y administrador")
	void shouldCountCancellationsByReason() {
		double customer = count("mangateca.orders.cancelled", "reason", "customer");
		double expired = count("mangateca.orders.cancelled", "reason", "expired");
		double admin = count("mangateca.orders.cancelled", "reason", "admin");

		UUID byCustomer = pendingOrder(published(1000, 5), 1, 1000);
		assertThat(this.client.cancel(byCustomer, this.token).getStatus().value()).isEqualTo(200);

		UUID overdue = pendingOrder(published(1000, 5), 1, 1000);
		this.clock.advance(Duration.ofMinutes(31));
		assertThat(this.expirationService.expireDue()).isGreaterThanOrEqualTo(1);
		assertThat(this.orders.status(overdue)).isEqualTo("CANCELLED");

		this.clock.set(Instant.now());
		UUID byAdmin = pendingOrder(published(1000, 5), 1, 1000);
		assertThat(this.client.adminCancel(byAdmin, "PENDING_PAYMENT", "nota", this.adminToken).getStatus().value())
			.isEqualTo(200);

		assertThat(count("mangateca.orders.cancelled", "reason", "customer")).isEqualTo(customer + 1);
		assertThat(count("mangateca.orders.cancelled", "reason", "expired")).isGreaterThanOrEqualTo(expired + 1);
		assertThat(count("mangateca.orders.cancelled", "reason", "admin")).isEqualTo(admin + 1);
	}

	@Test
	@DisplayName("US3-5: los inicios fallidos y el bloqueo de cuenta se cuentan, el bloqueo exactamente una vez")
	void shouldCountLoginFailuresAndLockoutOnce() {
		IdentityTestClient identity = new IdentityTestClient(this.restClient, this.userRepository,
				this.transactionTemplate);
		Session session = identity.registerAndLogin();
		double failures = count("mangateca.auth.login.failures");
		double lockouts = count("mangateca.auth.lockouts");

		identity.failLogins(session.email(), 5);

		assertThat(count("mangateca.auth.login.failures")).isEqualTo(failures + 5);
		assertThat(count("mangateca.auth.lockouts")).isEqualTo(lockouts + 1);
	}

	@Test
	@DisplayName("US3-1 / FR-017: las rutas se agrupan por plantilla y las inexistentes comparten una sola serie")
	void shouldBoundHttpMetricCardinality() {
		for (int i = 0; i < 3; i++) {
			this.restClient.get().uri("/api/v1/products/" + UUID.randomUUID()).exchange().returnResult(String.class);
		}
		this.restClient.get().uri("/api/v1/nope/1").exchange().returnResult(String.class);
		this.restClient.get().uri("/api/v1/otra/2").exchange().returnResult(String.class);

		List<String> uris = this.registry.find("http.server.requests")
			.timers()
			.stream()
			.map(timer -> timer.getId().getTag("uri"))
			.toList();
		assertThat(uris.stream().filter("/api/v1/products/{id}"::equals).count())
			.as("series de la plantilla (una por combinacion de estado)")
			.isGreaterThanOrEqualTo(1);
		assertThat(uris).noneMatch(uri -> uri != null && (uri.contains("nope") || uri.contains("otra")));
		assertThat(uris).noneMatch(uri -> uri != null && uri.matches(".*[0-9a-f]{8}-[0-9a-f]{4}-.*"));
		List<String> unmatched = this.registry.find("http.server.requests")
			.tag("status", "404")
			.timers()
			.stream()
			.map(Timer::getId)
			.map(id -> id.getTag("uri"))
			// El registro es compartido por todos los IT del contexto: solo cuentan las etiquetas que no son una
			// plantilla de ruta conocida (las rutas sin coincidencia deben colapsar en una sola).
			.filter(uri -> uri != null && !uri.contains("{") && !uri.startsWith("/api/v1/") || "UNKNOWN".equals(uri)
					|| "NOT_FOUND".equals(uri) || "/**".equals(uri))
			.distinct()
			.toList();
		assertThat(unmatched).hasSizeLessThanOrEqualTo(1);
	}

}
