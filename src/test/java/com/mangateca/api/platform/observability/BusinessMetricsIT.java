package com.mangateca.api.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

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
import com.mangateca.api.order.application.lifecycle.OrderExpirationService;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.payment.SimulatedNotificationQueue;
import com.mangateca.api.order.payment.WebhookSigner;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.identity.application.auth.AuthenticationService;
import com.mangateca.api.identity.application.auth.InvalidCredentialsException;
import com.mangateca.api.order.support.PaymentNotificationClient;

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
	private AuthenticationService authenticationService;

	@Autowired
	private TransactionTemplate transactionTemplate;

	@Autowired
	private SimulatedNotificationQueue notificationQueue;

	@Autowired
	private WebhookSigner signer;

	private OrderClient client;

	private PaymentNotificationClient webhooks;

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
		this.notificationQueue.drain();
		this.client = new OrderClient(this.restClient);
		this.webhooks = new PaymentNotificationClient(this.restClient, this.notificationQueue, this.signer, this.clock);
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
				Map.of(product, quantity), Map.of(product, price));
	}

	@Test
	@DisplayName("US3-1 / FR-018: el contexto registra las series de cada outcome y cada reason (su valor 0 lo fija OrderMetricsTests)")
	void shouldRegisterSeriesInContext() {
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
	@DisplayName("US3-2: crear una orden y pagarla suma orders.placed y payments{approved}")
	void shouldCountCreatedOrderAndApprovedPayment() {
		UUID product = published(1000, 5);
		UUID cartId = this.carts.cart(this.customerId);
		this.carts.line(cartId, product, 2, 1);
		double placedBefore = count("mangateca.orders.placed");
		double approved = count("mangateca.payments", "outcome", "approved");

		EntityExchangeResult<String> placed = this.client.place(5990, OrderClient.validAddress(), this.token);
		UUID orderId = UUID.fromString(OrderClient.json(placed).path("id").asString());
		EntityExchangeResult<String> paid = this.webhooks.payAndConfirm(this.client, orderId, "tok_visa", this.token);

		assertThat(placed.getStatus().value()).isEqualTo(201);
		assertThat(paid.getStatus().value()).isEqualTo(202);
		assertThat(count("mangateca.orders.placed")).isEqualTo(placedBefore + 1);
		assertThat(count("mangateca.payments", "outcome", "approved")).isEqualTo(approved + 1);
	}

	@Test
	@DisplayName("US3-3: un pago rechazado suma payments{declined}")
	void shouldCountDeclinedPayment() {
		UUID orderId = pendingOrder(published(1000, 5), 1, 1000);
		double declined = count("mangateca.payments", "outcome", "declined");

		EntityExchangeResult<String> result = this.webhooks.payAndConfirm(this.client, orderId, "tok_declined",
				this.token);

		assertThat(result.getStatus().value()).isEqualTo(202);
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
	@DisplayName("US3-4: una orden vencida que el cliente cancela, paga o el administrador transiciona cuenta como expired")
	void shouldCountExpiredWhenOverdueOrderIsTouched() {
		UUID toCancel = pendingOrder(published(1000, 5), 1, 1000);
		UUID toPay = pendingOrder(published(1000, 5), 1, 1000);
		UUID toTransition = pendingOrder(published(1000, 5), 1, 1000);
		this.clock.advance(Duration.ofMinutes(31));
		double expired = count("mangateca.orders.cancelled", "reason", "expired");
		double customer = count("mangateca.orders.cancelled", "reason", "customer");
		double admin = count("mangateca.orders.cancelled", "reason", "admin");

		assertThat(this.client.cancel(toCancel, this.token).getStatus().value()).isEqualTo(409);
		assertThat(this.client.pay(toPay, "tok_visa", this.token).getStatus().value()).isEqualTo(409);
		assertThat(this.client.adminCancel(toTransition, "PENDING_PAYMENT", "nota", this.adminToken).getStatus()
			.value()).isEqualTo(409);

		for (UUID order : new UUID[] { toCancel, toPay, toTransition }) {
			assertThat(this.orders.status(order)).as("la cancelacion por vencimiento se confirma").isEqualTo("CANCELLED");
		}
		assertThat(count("mangateca.orders.cancelled", "reason", "expired")).isEqualTo(expired + 3);
		assertThat(count("mangateca.orders.cancelled", "reason", "customer")).isEqualTo(customer);
		assertThat(count("mangateca.orders.cancelled", "reason", "admin")).isEqualTo(admin);
	}

	@Test
	@DisplayName("US3-5 / H11: 5 fallos no bloquean globalmente; 20 distribuidos bloquean y cuentan una vez")
	void shouldCountLoginFailuresAndLockoutOnce() {
		IdentityTestClient identity = new IdentityTestClient(this.restClient, this.userRepository,
				this.transactionTemplate);
		Session session = identity.registerAndLogin();
		double failures = count("mangateca.auth.login.failures");
		double lockouts = count("mangateca.auth.lockouts");

		identity.failLogins(session.email(), 5);
		assertThat(count("mangateca.auth.login.failures")).isEqualTo(failures + 5);
		assertThat(count("mangateca.auth.lockouts")).isEqualTo(lockouts);

		for (int i = 0; i < 15; i++) {
			String origin = "198.51.100." + (i / 4 + 1);
			org.assertj.core.api.Assertions.assertThatThrownBy(
					() -> this.authenticationService.login(session.email(), "wrong-" + origin, origin))
				.isInstanceOf(InvalidCredentialsException.class);
		}
		// Fallos posteriores con la cuenta ya bloqueada cuentan failure pero no vuelven a contar lockout
		for (int i = 0; i < 2; i++) {
			String origin = "203.0.113." + (50 + i);
			org.assertj.core.api.Assertions.assertThatThrownBy(
					() -> this.authenticationService.login(session.email(), "wrong-" + origin, origin))
				.isInstanceOf(InvalidCredentialsException.class);
		}

		assertThat(count("mangateca.auth.login.failures")).isEqualTo(failures + 22);
		assertThat(count("mangateca.auth.lockouts")).isEqualTo(lockouts + 1);
	}

	@Test
	@DisplayName("US3-1 / FR-017: las rutas se agrupan por plantilla y las inexistentes comparten una sola serie")
	void shouldBoundHttpMetricCardinality() {
		// Registro compartido por los IT del contexto: se compara antes y despues para aislar estas peticiones.
		Map<String, Long> before = requestCounts();
		for (int i = 0; i < 3; i++) {
			this.restClient.get().uri("/api/v1/products/" + UUID.randomUUID()).exchange().returnResult(String.class);
		}
		this.restClient.get().uri("/api/v1/nope/" + UUID.randomUUID()).exchange().returnResult(String.class);
		this.restClient.get().uri("/api/v1/otra/" + UUID.randomUUID()).exchange().returnResult(String.class);

		await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
			Map<String, Long> grown = grownSince(before, requestCounts());
			assertThat(grown).as("los tres ids de producto caen en su plantilla")
				.containsEntry("404 /api/v1/products/{id}", 3L);
			assertThat(grown).as("las dos rutas inexistentes caen en una sola serie, fuera de la plantilla")
				.hasSize(2)
				.containsValue(2L);
		});
		List<String> uris = this.registry.find("http.server.requests")
			.timers()
			.stream()
			.map(timer -> timer.getId().getTag("uri"))
			.toList();
		assertThat(uris).noneMatch(uri -> uri != null && (uri.contains("nope") || uri.contains("otra")));
		assertThat(uris).noneMatch(uri -> uri != null && uri.matches(".*[0-9a-f]{8}-[0-9a-f]{4}-.*"));
	}

	private static Map<String, Long> grownSince(Map<String, Long> before, Map<String, Long> after) {
		return after.entrySet()
			.stream()
			.filter(entry -> entry.getValue() > before.getOrDefault(entry.getKey(), 0L))
			.collect(Collectors.toMap(Map.Entry::getKey,
					entry -> entry.getValue() - before.getOrDefault(entry.getKey(), 0L)));
	}

	/** Peticiones por serie, con clave {@code "<status> <uri>"}. */
	private Map<String, Long> requestCounts() {
		return this.registry.find("http.server.requests")
			.timers()
			.stream()
			.collect(Collectors.toMap(timer -> timer.getId().getTag("status") + " " + timer.getId().getTag("uri"),
					Timer::count, Long::sum));
	}

}
