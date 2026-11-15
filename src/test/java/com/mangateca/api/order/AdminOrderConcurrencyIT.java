package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static com.mangateca.api.order.support.OrderClient.validAddress;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.application.lifecycle.OrderExpirationService;
import com.mangateca.api.order.payment.SimulatedNotificationQueue;
import com.mangateca.api.order.payment.WebhookSigner;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.order.support.PaymentNotificationClient;

/**
 * 008 FR-004 / SC-002 / SC-005 / research R12: la cancelación administrativa se serializa con el pago, con otra
 * cancelación (del administrador o del cliente), con el despacho y con la expiración. El stock vuelve como máximo una
 * vez y la operación que llega segunda recibe 409.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class AdminOrderConcurrencyIT {

	private static final int REPETITIONS = 10;

	private static final String STATUS_CONFLICT = "urn:mangateca:problem:order-status-conflict";

	private static final String NOTE = "Pedido fraudulento";

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MutableClock mutableClock;

	@Autowired
	private OrderExpirationService expirationService;

	@Autowired
	private SimulatedNotificationQueue notificationQueue;

	@Autowired
	private WebhookSigner signer;

	private OrderClient client;

	private PaymentNotificationClient webhooks;

	private OrderTestData orders;

	private CartTestData carts;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private UUID customer;

	private String customerToken;

	private String adminX;

	private String adminY;

	private UUID product;

	@BeforeEach
	void setUp() {
		this.mutableClock.set(Instant.now());
		this.notificationQueue.drain();
		this.client = new OrderClient(this.restClient);
		this.webhooks = new PaymentNotificationClient(this.restClient, this.notificationQueue, this.signer,
				this.mutableClock);
		this.orders = new OrderTestData(this.jdbc);
		this.carts = new CartTestData(this.jdbc);
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		this.orders.clear();
		this.carts.clear();
		this.catalog.clear();
		this.customer = UUID.randomUUID();
		this.customerToken = this.tokens.token(this.customer.toString(), List.of("CUSTOMER"), "ana@example.com");
		this.adminX = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "x-admin@example.com");
		this.adminY = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "y-admin@example.com");
		this.product = CartTestData.publishedProduct(this.catalog, this.inventory, "P " + UUID.randomUUID(), 1000, 7);
	}

	@RepeatedTest(REPETITIONS)
	@DisplayName("US1 escenario «Cancelación concurrente con un pago»: PAID sin RELEASE o CANCELLED sin APPROVED; la segunda recibe 409")
	void shouldSerializeAdminCancellationAndPayment() throws Exception {
		UUID orderId = placedOrder();

		List<EntityExchangeResult<String>> results = concurrently(
				() -> this.client.adminCancel(orderId, "PENDING_PAYMENT", NOTE, this.adminX),
				() -> this.client.pay(orderId, "tok_visa", this.customerToken));

		EntityExchangeResult<String> cancellation = results.get(0);
		EntityExchangeResult<String> payment = results.get(1);
		assertThat(cancellation.getStatus().value()).isEqualTo(200);
		if (payment.getStatus().value() == 202) {
			this.webhooks.deliverAll();
			assertThat(this.orders.status(orderId)).isEqualTo("CANCELLED");
			assertThat(this.orders.cancellationReason(orderId)).isEqualTo("ADMIN");
			assertThat(this.orders.attempts(orderId)).singleElement()
				.satisfies(attempt -> assertThat(attempt.get("result")).isEqualTo("APPROVED"));
			assertThat(this.orders.refunds(orderId)).singleElement()
				.satisfies(refund -> assertThat(refund.get("reason")).isEqualTo("LATE_APPROVAL"));
			assertThat(this.orders.movements(this.product, "RELEASE")).hasSize(1);
			assertThat(stock()).isEqualTo(7);
		}
		else {
			assertThat(payment.getStatus().value()).isEqualTo(409);
			assertThat(json(payment).path("type").asString()).isEqualTo(STATUS_CONFLICT);
			assertThat(this.orders.status(orderId)).isEqualTo("CANCELLED");
			assertThat(this.orders.cancellationReason(orderId)).isEqualTo("ADMIN");
			assertThat(this.orders.attempts(orderId)).noneMatch(attempt -> "APPROVED".equals(attempt.get("result")));
			assertThat(this.orders.refunds(orderId)).isEmpty();
			assertThat(this.orders.movements(this.product, "RELEASE")).hasSize(1);
			assertThat(stock()).isEqualTo(7);
		}
	}

	@RepeatedTest(REPETITIONS)
	@DisplayName("US1 escenario «Doble cancelación simultánea»: un 200 y un 409; el stock aumenta en 2 una sola vez")
	void shouldCancelOnlyOnceOnConcurrentAdminCancellations() throws Exception {
		UUID orderId = placedOrder();

		List<EntityExchangeResult<String>> results = concurrently(
				() -> this.client.adminCancel(orderId, "PENDING_PAYMENT", NOTE, this.adminX),
				() -> this.client.adminCancel(orderId, "PENDING_PAYMENT", NOTE, this.adminY));

		assertThat(statuses(results)).containsExactlyInAnyOrder(200, 409);
		assertThat(json(byStatus(results, 409)).path("type").asString()).isEqualTo(STATUS_CONFLICT);
		assertThat(this.orders.status(orderId)).isEqualTo("CANCELLED");
		assertThat(this.orders.movements(this.product, "RELEASE")).singleElement()
			.satisfies(movement -> assertThat(((Number) movement.get("delta")).intValue()).isEqualTo(2));
		assertThat(stock()).isEqualTo(7);
	}

	@RepeatedTest(REPETITIONS)
	@DisplayName("Edge Cases: cancelación y despacho simultáneos de otro administrador sobre una orden PAID → uno gana, el otro 409")
	void shouldSerializeAdminCancellationAndDispatch() throws Exception {
		UUID orderId = placedOrder();
		this.webhooks.payAndConfirm(this.client, orderId, "tok_visa", this.customerToken);

		List<EntityExchangeResult<String>> results = concurrently(
				() -> this.client.adminCancel(orderId, "PAID", NOTE, this.adminX),
				() -> this.client.adminShip(orderId, "CHILEXPRESS", "CHX-123456", this.adminY));

		EntityExchangeResult<String> cancellation = results.get(0);
		assertThat(statuses(results)).containsExactlyInAnyOrder(200, 409);
		assertThat(json(byStatus(results, 409)).path("type").asString()).isEqualTo(STATUS_CONFLICT);
		if (cancellation.getStatus().value() == 200) {
			assertThat(this.orders.status(orderId)).isEqualTo("CANCELLED");
			assertThat(this.orders.refunds(orderId)).hasSize(1);
			assertThat(this.orders.movements(this.product, "RELEASE")).hasSize(1);
			assertThat(stock()).isEqualTo(7);
		}
		else {
			assertThat(this.orders.status(orderId)).isEqualTo("SHIPPED");
			assertThat(this.orders.refunds(orderId)).isEmpty();
			assertThat(this.orders.movements(this.product, "RELEASE")).isEmpty();
			assertThat(stock()).isEqualTo(5);
		}
	}

	@RepeatedTest(REPETITIONS)
	@DisplayName("FR-004 / SC-002: cancelación del administrador y del cliente simultáneas → un 200 y un 409, motivo ADMIN o CUSTOMER y un solo RELEASE")
	void shouldSerializeAdminAndCustomerCancellations() throws Exception {
		UUID orderId = placedOrder();

		List<EntityExchangeResult<String>> results = concurrently(
				() -> this.client.adminCancel(orderId, "PENDING_PAYMENT", NOTE, this.adminX),
				() -> this.client.cancel(orderId, this.customerToken));

		EntityExchangeResult<String> adminCancellation = results.get(0);
		assertThat(statuses(results)).containsExactlyInAnyOrder(200, 409);
		assertThat(json(byStatus(results, 409)).path("type").asString()).isEqualTo(STATUS_CONFLICT);
		assertThat(this.orders.status(orderId)).isEqualTo("CANCELLED");
		assertThat(this.orders.cancellationReason(orderId))
			.isEqualTo(adminCancellation.getStatus().value() == 200 ? "ADMIN" : "CUSTOMER");
		assertThat(this.orders.movements(this.product, "RELEASE")).hasSize(1);
		assertThat(stock()).isEqualTo(7);
	}

	@RepeatedTest(REPETITIONS)
	@DisplayName("FR-004 / FR-006: cancelación del administrador y expiración simultáneas → 409, CANCELLED/EXPIRED y el stock vuelve una vez")
	void shouldSerializeAdminCancellationAndExpiration() throws Exception {
		UUID orderId = placedOrder();
		this.mutableClock.advance(Duration.ofMinutes(31));

		List<Object> results = concurrently(
				() -> this.client.adminCancel(orderId, "PENDING_PAYMENT", NOTE, this.adminX),
				() -> this.expirationService.expireDue());

		@SuppressWarnings("unchecked")
		EntityExchangeResult<String> cancellation = (EntityExchangeResult<String>) results.get(0);
		assertThat(cancellation.getStatus().value()).isEqualTo(409);
		assertThat(json(cancellation).path("type").asString()).isEqualTo(STATUS_CONFLICT);
		assertThat(this.orders.status(orderId)).isEqualTo("CANCELLED");
		assertThat(this.orders.cancellationReason(orderId)).isEqualTo("EXPIRED");
		assertThat(this.orders.movements(this.product, "RELEASE")).singleElement()
			.satisfies(movement -> assertThat(((Number) movement.get("delta")).intValue()).isEqualTo(2));
		assertThat(stock()).isEqualTo(7);
	}

	// --- helpers ---

	/** Orden 2 × P creada por HTTP como CUSTOMER (stock de P: 7 → 5). */
	private UUID placedOrder() {
		this.carts.line(this.carts.cart(this.customer), this.product, 2, 1);
		EntityExchangeResult<String> placed = this.client.place(5990, validAddress(), this.customerToken);
		assertThat(placed.getStatus().value()).isEqualTo(201);
		return UUID.fromString(json(placed).path("id").asString());
	}

	private int stock() {
		return ((Number) this.inventory.findStock(this.product).orElseThrow().get("quantity")).intValue();
	}

	/** Lanza ambas llamadas a la vez (mismo latch) y devuelve sus respuestas en el orden de los argumentos. */
	private static <T> List<T> concurrently(Supplier<? extends T> first, Supplier<? extends T> second)
			throws Exception {
		CountDownLatch start = new CountDownLatch(1);
		try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
			List<Future<T>> futures = List.<Supplier<? extends T>>of(first, second)
				.stream()
				.map(call -> executor.submit(() -> {
					start.await();
					return (T) call.get();
				}))
				.toList();
			start.countDown();
			List<T> results = new ArrayList<>();
			for (Future<T> future : futures) {
				results.add(future.get(30, TimeUnit.SECONDS));
			}
			return results;
		}
	}

	private static List<Integer> statuses(List<EntityExchangeResult<String>> results) {
		return results.stream().map(result -> result.getStatus().value()).toList();
	}

	private static EntityExchangeResult<String> byStatus(List<EntityExchangeResult<String>> results, int status) {
		return results.stream().filter(result -> result.getStatus().value() == status).findFirst().orElseThrow();
	}

}
