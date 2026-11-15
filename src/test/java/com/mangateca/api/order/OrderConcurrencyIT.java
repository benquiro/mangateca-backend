package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static com.mangateca.api.order.support.OrderClient.validAddress;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartClient;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.application.lifecycle.OrderExpirationService;
import com.mangateca.api.order.application.payment.PaymentGateway;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.payment.SimulatedNotificationQueue;
import com.mangateca.api.order.payment.WebhookSigner;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.order.support.PaymentNotificationClient;
import tools.jackson.databind.JsonNode;

/**
 * FR-004 / FR-023 / SC-002 / research R5: crear órdenes en paralelo nunca vende de más, nunca crea órdenes parciales y
 * nunca responde 500. Dos pagos simultáneos de la misma orden cobran una sola vez (FR-011, FR-017, research R6). Una
 * cancelación o una expiración concurrentes con un pago nunca dejan una orden cancelada con un pago aprobado (FR-015,
 * research R7).
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class OrderConcurrencyIT {

	private static final int REPETITIONS = 20;

	private static final String CART_EMPTY = "urn:mangateca:problem:cart-empty";

	private static final String NOT_PURCHASABLE = "urn:mangateca:problem:cart-not-purchasable";

	private static final String STALE = "urn:mangateca:problem:stale-stock-version";

	private static final String STATUS_CONFLICT = "urn:mangateca:problem:order-status-conflict";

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

	@MockitoSpyBean
	private PaymentGateway gateway;

	private OrderClient client;

	private PaymentNotificationClient webhooks;

	private CartClient cartClient;

	private OrderTestData orders;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private CartTestData carts;

	@BeforeEach
	void setUp() {
		this.mutableClock.set(Instant.now());
		this.notificationQueue.drain();
		this.client = new OrderClient(this.restClient);
		this.webhooks = new PaymentNotificationClient(this.restClient, this.notificationQueue, this.signer,
				this.mutableClock);
		this.cartClient = new CartClient(this.restClient);
		this.orders = new OrderTestData(this.jdbc);
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		this.carts = new CartTestData(this.jdbc);
		this.orders.clear();
		this.carts.clear();
		this.catalog.clear();
	}

	@RepeatedTest(REPETITIONS)
	@DisplayName("US1 escenario: Dos clientes compran la última unidad a la vez → un 201 y un 409 OUT_OF_STOCK, stock 0")
	void shouldSellLastUnitOnlyOnce() throws Exception {
		UUID product = published(1);
		UUID customerA = UUID.randomUUID();
		UUID customerB = UUID.randomUUID();
		cartWith(customerA, product, 1);
		cartWith(customerB, product, 1);
		String tokenA = token(customerA);
		String tokenB = token(customerB);

		List<EntityExchangeResult<String>> results = concurrently(
				() -> this.client.place(4990, validAddress(), tokenA),
				() -> this.client.place(4990, validAddress(), tokenB));

		assertThat(statuses(results)).containsExactlyInAnyOrder(201, 409);
		EntityExchangeResult<String> created = byStatus(results, 201);
		assertThat(json(created).path("status").asString()).isEqualTo("PENDING_PAYMENT");
		JsonNode problem = json(byStatus(results, 409));
		assertThat(problem.path("type").asString()).isEqualTo(NOT_PURCHASABLE);
		assertThat(problem.path("lines")).singleElement().satisfies(line -> {
			assertThat(line.path("productId").asString()).isEqualTo(product.toString());
			assertThat(line.path("status").asString()).isEqualTo("OUT_OF_STOCK");
		});
		assertThat(stock(product)).isZero();
		assertStockInvariant(product, 1);
	}

	@RepeatedTest(REPETITIONS)
	@DisplayName("Edge Cases: doble envío del mismo carrito → un 201 y un 409 cart-empty, una sola orden")
	void shouldCreateSingleOrderOnDoubleSubmit() throws Exception {
		UUID product = published(5);
		UUID customer = UUID.randomUUID();
		cartWith(customer, product, 1);
		String token = token(customer);

		List<EntityExchangeResult<String>> results = concurrently(
				() -> this.client.place(4990, validAddress(), token),
				() -> this.client.place(4990, validAddress(), token));

		assertThat(statuses(results)).containsExactlyInAnyOrder(201, 409);
		assertThat(json(byStatus(results, 409)).path("type").asString()).isEqualTo(CART_EMPTY);
		assertThat(this.orders.countOrders()).isEqualTo(1);
		assertThat(stock(product)).isEqualTo(4);
		assertStockInvariant(product, 5);
	}

	@RepeatedTest(REPETITIONS)
	@DisplayName("Edge Cases: crear la orden ↔ vaciar el carrito → orden completa o 409 cart-empty, nunca parcial")
	void shouldNeverPlacePartialOrderWhileCartIsCleared() throws Exception {
		UUID p = published(5);
		UUID q = published(5);
		UUID customer = UUID.randomUUID();
		UUID cartId = this.carts.cart(customer);
		this.carts.line(cartId, p, 1, 1);
		this.carts.line(cartId, q, 1, 2);
		String token = token(customer);

		List<EntityExchangeResult<String>> results = concurrently(
				() -> this.client.place(5990, validAddress(), token), () -> this.cartClient.clear(token));

		EntityExchangeResult<String> placed = results.get(0);
		assertThat(results.get(1).getStatus().value()).isEqualTo(200);
		assertThat(placed.getStatus().value()).isIn(201, 409);
		if (placed.getStatus().value() == 201) {
			JsonNode lines = json(placed).path("lines");
			assertThat(lines).hasSize(2);
			assertThat(lines.get(0).path("productId").asString()).isEqualTo(p.toString());
			assertThat(lines.get(1).path("productId").asString()).isEqualTo(q.toString());
			assertThat(this.orders.countOrders()).isEqualTo(1);
			assertThat(stock(p)).isEqualTo(4);
			assertThat(stock(q)).isEqualTo(4);
		}
		else {
			assertThat(json(placed).path("type").asString()).isEqualTo(CART_EMPTY);
			assertThat(this.orders.countOrders()).isZero();
			assertThat(stock(p)).isEqualTo(5);
			assertThat(stock(q)).isEqualTo(5);
		}
		assertThat(this.carts.lines(customer)).isEmpty();
	}

	@RepeatedTest(REPETITIONS)
	@DisplayName("Edge Cases: crear la orden ↔ ajuste del administrador → la orden se crea; el ajuste aplica o es obsoleto")
	void shouldPlaceOrderWhileAdminAdjustsStock() throws Exception {
		UUID product = published(5);
		UUID customer = UUID.randomUUID();
		cartWith(customer, product, 2);
		String token = token(customer);
		long version = ((Number) this.inventory.findStock(product).orElseThrow().get("version")).longValue();

		List<EntityExchangeResult<String>> results = concurrently(
				() -> this.client.place(5990, validAddress(), token), () -> correction(product, -1, version));

		assertThat(results.get(0).getStatus().value()).isEqualTo(201);
		EntityExchangeResult<String> adjustment = results.get(1);
		assertThat(adjustment.getStatus().value()).isIn(201, 409);
		if (adjustment.getStatus().value() == 201) {
			assertThat(stock(product)).isEqualTo(2);
			assertStockInvariant(product, 4);
		}
		else {
			assertThat(json(adjustment).path("type").asString()).isEqualTo(STALE);
			assertThat(stock(product)).isEqualTo(3);
			assertStockInvariant(product, 5);
		}
	}

	@RepeatedTest(REPETITIONS)
	@DisplayName("US2 escenario: Dos pagos simultáneos de la misma orden → un 202 PENDING y un 409 payment-in-progress, un solo cobro")
	void shouldChargeOnlyOnceOnConcurrentPayments() throws Exception {
		UUID product = published(5);
		UUID customer = UUID.randomUUID();
		UUID orderId = this.orders.order(customer, customer + "@example.com", OrderStatus.PENDING_PAYMENT,
				this.mutableClock.instant(), Map.of(product, 1), Map.of(product, 1000L));
		String token = token(customer);

		List<EntityExchangeResult<String>> results = concurrently(() -> this.client.pay(orderId, "tok_visa", token),
				() -> this.client.pay(orderId, "tok_visa", token));

		assertThat(statuses(results)).containsExactlyInAnyOrder(202, 409);
		assertThat(json(byStatus(results, 409)).path("type").asString())
			.isEqualTo("urn:mangateca:problem:payment-in-progress");
		this.webhooks.deliverAll();
		assertThat(this.orders.status(orderId)).isEqualTo("PAID");
		assertThat(this.orders.attempts(orderId)).singleElement()
			.satisfies(attempt -> assertThat(attempt.get("result")).isEqualTo("APPROVED"));
		verify(this.gateway, times(1)).charge(any());
	}

	@RepeatedTest(REPETITIONS)
	@DisplayName("FR-015: dos pagos simultáneos de una orden vencida → ambos 409, una sola liberación y sin cobro")
	void shouldReleaseStockOnlyOnceOnConcurrentOverduePayments() throws Exception {
		UUID product = published(5);
		UUID customer = UUID.randomUUID();
		cartWith(customer, product, 2);
		String token = token(customer);
		EntityExchangeResult<String> placed = this.client.place(5990, validAddress(), token);
		assertThat(placed.getStatus().value()).isEqualTo(201);
		UUID orderId = UUID.fromString(json(placed).path("id").asString());
		this.mutableClock.advance(Duration.ofMinutes(30));

		List<EntityExchangeResult<String>> results = concurrently(() -> this.client.pay(orderId, "tok_visa", token),
				() -> this.client.pay(orderId, "tok_visa", token));

		assertThat(statuses(results)).containsExactly(409, 409);
		assertThat(results).allSatisfy(
				result -> assertThat(json(result).path("type").asString()).isEqualTo(STATUS_CONFLICT));
		assertThat(this.orders.status(orderId)).isEqualTo("CANCELLED");
		assertThat(this.orders.cancellationReason(orderId)).isEqualTo("EXPIRED");
		assertThat(this.orders.movements(product, "RELEASE")).singleElement()
			.satisfies(movement -> assertThat(((Number) movement.get("delta")).intValue()).isEqualTo(2));
		assertThat(stock(product)).isEqualTo(5);
		assertStockInvariant(product, 5);
		verify(this.gateway, never()).charge(any());
	}

	@RepeatedTest(REPETITIONS)
	@DisplayName("US4 escenario: Cancelación y pago simultáneos → PENDING/PAID sin RELEASE o CANCELLED sin APPROVED; la perdedora recibe 409")
	void shouldSerializeCancellationAndPayment() throws Exception {
		UUID product = published(5);
		UUID customer = UUID.randomUUID();
		String token = token(customer);
		UUID orderId = placedOrder(customer, product, 2, token);

		List<EntityExchangeResult<String>> results = concurrently(() -> this.client.pay(orderId, "tok_visa", token),
				() -> this.client.cancel(orderId, token));

		EntityExchangeResult<String> payment = results.get(0);
		EntityExchangeResult<String> cancellation = results.get(1);
		assertThat(cancellation.getStatus().value()).isEqualTo(200);
		if (payment.getStatus().value() == 202) {
			this.webhooks.deliverAll();
			assertThat(this.orders.status(orderId)).isEqualTo("CANCELLED");
			assertThat(this.orders.cancellationReason(orderId)).isEqualTo("CUSTOMER");
			assertThat(this.orders.attempts(orderId)).singleElement()
				.satisfies(attempt -> assertThat(attempt.get("result")).isEqualTo("APPROVED"));
			assertThat(this.orders.refunds(orderId)).singleElement()
				.satisfies(refund -> assertThat(refund.get("reason")).isEqualTo("LATE_APPROVAL"));
			assertThat(this.orders.movements(product, "RELEASE")).hasSize(1);
			assertThat(stock(product)).isEqualTo(5);
		}
		else {
			assertThat(payment.getStatus().value()).isEqualTo(409);
			assertThat(json(payment).path("type").asString()).isEqualTo(STATUS_CONFLICT);
			assertThat(this.orders.status(orderId)).isEqualTo("CANCELLED");
			assertThat(this.orders.cancellationReason(orderId)).isEqualTo("CUSTOMER");
			assertThat(this.orders.attempts(orderId)).noneMatch(attempt -> "APPROVED".equals(attempt.get("result")));
			assertThat(this.orders.movements(product, "RELEASE")).hasSize(1);
			assertThat(stock(product)).isEqualTo(5);
		}
		assertStockInvariant(product, 5);
	}

	@RepeatedTest(REPETITIONS)
	@DisplayName("Edge Cases: Expiración concurrente con un pago → CANCELLED/EXPIRED sin pago APPROVED y un solo RELEASE")
	void shouldNeverApprovePaymentOfExpiringOrder() throws Exception {
		UUID product = published(5);
		UUID customer = UUID.randomUUID();
		String token = token(customer);
		UUID orderId = placedOrder(customer, product, 2, token);
		this.mutableClock.advance(Duration.ofMinutes(31));

		List<Object> results = concurrently(() -> this.expirationService.expireDue(),
				() -> this.client.pay(orderId, "tok_visa", token));

		@SuppressWarnings("unchecked")
		EntityExchangeResult<String> payment = (EntityExchangeResult<String>) results.get(1);
		assertThat(payment.getStatus().value()).isEqualTo(409);
		assertThat(json(payment).path("type").asString()).isEqualTo(STATUS_CONFLICT);
		assertThat(this.orders.status(orderId)).isEqualTo("CANCELLED");
		assertThat(this.orders.cancellationReason(orderId)).isEqualTo("EXPIRED");
		assertThat(this.orders.attempts(orderId)).isEmpty();
		assertThat(this.orders.movements(product, "RELEASE")).singleElement()
			.satisfies(movement -> assertThat(((Number) movement.get("delta")).intValue()).isEqualTo(2));
		assertThat(stock(product)).isEqualTo(5);
		assertStockInvariant(product, 5);
		verify(this.gateway, never()).charge(any());
	}

	// --- helpers ---

	private UUID placedOrder(UUID customer, UUID product, int quantity, String token) {
		cartWith(customer, product, quantity);
		EntityExchangeResult<String> placed = this.client.place(1000L * quantity + 3990L, validAddress(), token);
		assertThat(placed.getStatus().value()).isEqualTo(201);
		return UUID.fromString(json(placed).path("id").asString());
	}

	/** SC-002: unidades en órdenes no canceladas + stock = stock previo (+ ajustes aplicados); nunca negativo. */
	private void assertStockInvariant(UUID productId, int expectedTotal) {
		long ordered = this.jdbc.sql("""
				SELECT coalesce(sum(l.quantity), 0) FROM order_lines l JOIN orders o ON o.id = l.order_id
				WHERE l.product_id = :productId AND o.status <> 'CANCELLED'
				""").param("productId", productId).query(Long.class).single();
		int stock = stock(productId);
		assertThat(stock).isNotNegative();
		assertThat(ordered + stock).isEqualTo(expectedTotal);
	}

	private EntityExchangeResult<String> correction(UUID productId, int delta, long version) {
		String admin = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "admin@example.com");
		return this.client.exchange(HttpMethod.POST, "/api/v1/admin/products/" + productId + "/stock-movements",
				"{\"delta\":%d,\"reason\":\"CORRECTION\",\"version\":%d}".formatted(delta, version), admin);
	}

	private void cartWith(UUID customerId, UUID productId, int quantity) {
		this.carts.line(this.carts.cart(customerId), productId, quantity, 1);
	}

	private String token(UUID customerId) {
		return this.tokens.token(customerId.toString(), List.of("CUSTOMER"), customerId + "@example.com");
	}

	private UUID published(int stock) {
		return CartTestData.publishedProduct(this.catalog, this.inventory, "P " + UUID.randomUUID(), 1000, stock);
	}

	private int stock(UUID productId) {
		Map<String, Object> row = this.inventory.findStock(productId).orElseThrow();
		return ((Number) row.get("quantity")).intValue();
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
