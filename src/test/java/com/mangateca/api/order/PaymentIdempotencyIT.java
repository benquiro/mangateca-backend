package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static com.mangateca.api.order.support.OrderClient.validAddress;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.application.idempotency.PaymentFingerprints;
import com.mangateca.api.order.application.idempotency.PaymentIdempotency;
import com.mangateca.api.order.application.idempotency.PaymentIdempotencyCleanupService;
import com.mangateca.api.order.application.payment.ChargeRequest;
import com.mangateca.api.order.payment.SimulatedNotificationQueue;
import com.mangateca.api.order.payment.SimulatedPaymentGateway;
import com.mangateca.api.order.payment.WebhookSigner;
import com.mangateca.api.order.scheduling.PaymentIdempotencyCleanupJob;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.order.support.PaymentNotificationClient;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;

/**
 * US2: idempotencia del cliente en {@code POST /api/v1/orders/{orderId}/payments} (FR-008…FR-017, SC-001, SC-005).
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class PaymentIdempotencyIT {

	private static final String EMAIL = "cliente@example.com";

	private static final String OTHER_EMAIL = "otro@example.com";

	@Autowired
	private ApplicationContext context;

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MutableClock clock;

	@Autowired
	private SimulatedNotificationQueue notificationQueue;

	@Autowired
	private WebhookSigner signer;

	@Autowired
	private PaymentFingerprints fingerprints;

	@Autowired
	private PaymentIdempotency idempotency;

	@Autowired
	private PaymentIdempotencyCleanupService cleanupService;

	@MockitoSpyBean
	private SimulatedPaymentGateway gateway;

	private OrderClient orders;

	private PaymentNotificationClient webhooks;

	private OrderTestData orderData;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private CartTestData carts;

	private UUID customerId;

	private String token;

	@BeforeEach
	void setUp() {
		this.clock.set(Instant.now());
		this.notificationQueue.drain();
		this.orders = new OrderClient(this.restClient);
		this.webhooks = new PaymentNotificationClient(this.restClient, this.notificationQueue, this.signer, this.clock);
		this.orderData = new OrderTestData(this.jdbc);
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		this.carts = new CartTestData(this.jdbc);
		this.orderData.clear();
		this.carts.clear();
		this.catalog.clear();
		this.customerId = UUID.randomUUID();
		this.token = this.tokens.token(this.customerId.toString(), List.of("CUSTOMER"), EMAIL);
		clearInvocations(this.gateway);
	}

	@Test
	@DisplayName("SC-001 / FR-011: 100 reintentos con la misma Idempotency-Key cobran 1 vez y devuelven la respuesta exacta")
	void shouldReplayIdenticalResponseAcross100Retries() {
		UUID orderId = placedOrder(this.customerId, this.token, 10);
		String key = "idem-100-" + UUID.randomUUID();

		EntityExchangeResult<String> first = this.orders.pay(orderId, "tok_visa", key, this.token);
		assertThat(first.getStatus().value()).isEqualTo(202);
		assertThat(first.getResponseHeaders().get("Idempotent-Replayed")).isNull();
		String firstBody = first.getResponseBody();

		for (int i = 0; i < 99; i++) {
			EntityExchangeResult<String> retry = this.orders.pay(orderId, "tok_visa", key, this.token);
			assertThat(retry.getStatus().value()).isEqualTo(202);
			assertThat(retry.getResponseHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
			assertThat(retry.getResponseBody()).isEqualTo(firstBody);
		}

		verify(this.gateway, times(1)).charge(any());
		assertThat(this.gateway.chargeCount(this.fingerprints.chargeKey(this.customerId, key))).isEqualTo(1);
		assertThat(this.orderData.attempts(orderId)).hasSize(1);
		assertNoTokenPersistedInIdempotencyTable("tok_visa");
	}

	@Test
	@DisplayName("FR-010: reutilizar la clave con otro token u otra orden responde 422 idempotency-key-reused sin cobrar")
	void shouldRejectDifferentOrderOrTokenWith422() {
		UUID orderOne = placedOrder(this.customerId, this.token, 10);
		UUID orderTwo = placedOrder(this.customerId, this.token, 10);
		String key = "idem-reused-" + UUID.randomUUID();

		EntityExchangeResult<String> first = this.orders.pay(orderOne, "tok_visa", key, this.token);
		assertThat(first.getStatus().value()).isEqualTo(202);

		EntityExchangeResult<String> differentToken = this.orders.pay(orderOne, "tok_mastercard", key, this.token);
		assertThat(differentToken.getStatus().value()).isEqualTo(422);
		assertThat(json(differentToken).path("type").asString())
			.isEqualTo("urn:mangateca:problem:idempotency-key-reused");

		EntityExchangeResult<String> differentOrder = this.orders.pay(orderTwo, "tok_visa", key, this.token);
		assertThat(differentOrder.getStatus().value()).isEqualTo(422);
		assertThat(json(differentOrder).path("type").asString())
			.isEqualTo("urn:mangateca:problem:idempotency-key-reused");

		verify(this.gateway, times(1)).charge(any());
		assertNoTokenPersistedInIdempotencyTable("tok_mastercard");
	}

	@Test
	@DisplayName("FR-009: el espacio de Idempotency-Key se aísla por cliente")
	void shouldIsolateKeysAcrossCustomers() {
		UUID otherCustomer = UUID.randomUUID();
		String otherToken = this.tokens.token(otherCustomer.toString(), List.of("CUSTOMER"), OTHER_EMAIL);
		UUID orderOne = placedOrder(this.customerId, this.token, 10);
		UUID orderTwo = placedOrder(otherCustomer, otherToken, 10);
		String sharedKey = "shared-key-" + UUID.randomUUID();

		EntityExchangeResult<String> first = this.orders.pay(orderOne, "tok_visa", sharedKey, this.token);
		EntityExchangeResult<String> second = this.orders.pay(orderTwo, "tok_visa", sharedKey, otherToken);

		assertThat(first.getStatus().value()).isEqualTo(202);
		assertThat(first.getResponseHeaders().get("Idempotent-Replayed")).isNull();
		assertThat(second.getStatus().value()).isEqualTo(202);
		assertThat(second.getResponseHeaders().get("Idempotent-Replayed")).isNull();
		verify(this.gateway, times(2)).charge(any());
	}

	@Test
	@DisplayName("FR-012: una petición simultánea mientras la clave está IN_PROGRESS responde 409 y el reintento posterior reintenta cacheado")
	void shouldReturn409WhileInProgressAndReplayAfterCompletion() throws Exception {
		UUID orderId = placedOrder(this.customerId, this.token, 10);
		String key = "idem-concurrent-" + UUID.randomUUID();
		CountDownLatch entered = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);

		doAnswer(invocation -> {
			entered.countDown();
			assertThat(release.await(5, TimeUnit.SECONDS)).isTrue();
			return invocation.callRealMethod();
		}).when(this.gateway).charge(any(ChargeRequest.class));

		ExecutorService pool = Executors.newSingleThreadExecutor();
		try {
			Future<EntityExchangeResult<String>> firstFuture = pool
				.submit(() -> this.orders.pay(orderId, "tok_visa", key, this.token));
			assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();

			EntityExchangeResult<String> concurrent = this.orders.pay(orderId, "tok_visa", key, this.token);
			assertThat(concurrent.getStatus().value()).isEqualTo(409);
			assertThat(json(concurrent).path("type").asString())
				.isEqualTo("urn:mangateca:problem:idempotency-key-in-progress");

			release.countDown();
			EntityExchangeResult<String> first = firstFuture.get(5, TimeUnit.SECONDS);
			assertThat(first.getStatus().value()).isEqualTo(202);

			EntityExchangeResult<String> after = this.orders.pay(orderId, "tok_visa", key, this.token);
			assertThat(after.getStatus().value()).isEqualTo(202);
			assertThat(after.getResponseHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
			assertThat(after.getResponseBody()).isEqualTo(first.getResponseBody());
			verify(this.gateway, times(1)).charge(any());
		}
		finally {
			release.countDown();
			pool.shutdownNow();
			doCallRealMethod().when(this.gateway).charge(any(ChargeRequest.class));
		}
	}

	@Test
	@DisplayName("FR-013: una clave IN_PROGRESS bloqueada más de 30 s es retomada por el reintento siguiente")
	void shouldTakeOverAbandonedInProgressLockAfter30Seconds() {
		UUID orderId = placedOrder(this.customerId, this.token, 10);
		String key = "idem-stale-" + UUID.randomUUID();
		byte[] fingerprint = this.fingerprints.fingerprint(orderId, "tok_visa");
		this.idempotency.begin(this.customerId, key, fingerprint);

		this.clock.advance(Duration.ofSeconds(30));
		EntityExchangeResult<String> stillLocked = this.orders.pay(orderId, "tok_visa", key, this.token);
		assertThat(stillLocked.getStatus().value()).isEqualTo(409);
		assertThat(json(stillLocked).path("type").asString())
			.isEqualTo("urn:mangateca:problem:idempotency-key-in-progress");

		this.clock.advance(Duration.ofSeconds(1));
		EntityExchangeResult<String> recovered = this.orders.pay(orderId, "tok_visa", key, this.token);
		assertThat(recovered.getStatus().value()).isEqualTo(202);
		assertThat(recovered.getResponseHeaders().get("Idempotent-Replayed")).isNull();

		EntityExchangeResult<String> replayed = this.orders.pay(orderId, "tok_visa", key, this.token);
		assertThat(replayed.getStatus().value()).isEqualTo(202);
		assertThat(replayed.getResponseHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
		assertThat(replayed.getResponseBody()).isEqualTo(recovered.getResponseBody());
		verify(this.gateway, times(1)).charge(any());
	}

	@Test
	@DisplayName("FR-015: los fallos definitivos 404 y 409 order-status-conflict quedan cacheados y se reproducen en reintentos")
	void shouldCache404And409OrderStatusConflictAcrossRetries() {
		String key404 = "idem-404-" + UUID.randomUUID();
		UUID missingOrder = UUID.randomUUID();
		EntityExchangeResult<String> notFoundFirst = this.orders.pay(missingOrder, "tok_visa", key404, this.token);
		EntityExchangeResult<String> notFoundRetry = this.orders.pay(missingOrder, "tok_visa", key404, this.token);

		assertThat(notFoundFirst.getStatus().value()).isEqualTo(404);
		assertThat(notFoundRetry.getStatus().value()).isEqualTo(404);
		assertThat(notFoundRetry.getResponseHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
		assertThat(notFoundRetry.getResponseBody()).isEqualTo(notFoundFirst.getResponseBody());

		UUID cancelledOrder = placedOrder(this.customerId, this.token, 10);
		assertThat(this.orders.cancel(cancelledOrder, this.token).getStatus().value()).isEqualTo(200);
		String key409 = "idem-409-status-" + UUID.randomUUID();

		EntityExchangeResult<String> conflictFirst = this.orders.pay(cancelledOrder, "tok_visa", key409, this.token);
		EntityExchangeResult<String> conflictRetry = this.orders.pay(cancelledOrder, "tok_visa", key409, this.token);

		assertThat(conflictFirst.getStatus().value()).isEqualTo(409);
		assertThat(json(conflictFirst).path("type").asString())
			.isEqualTo("urn:mangateca:problem:order-status-conflict");
		assertThat(conflictRetry.getStatus().value()).isEqualTo(409);
		assertThat(conflictRetry.getResponseHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
		assertThat(conflictRetry.getResponseBody()).isEqualTo(conflictFirst.getResponseBody());
	}

	@Test
	@DisplayName("FR-015 / FR-039: los fallos transitorios 503 y 409 payment-in-progress liberan la clave y no filtran el token")
	void shouldReleaseKeyOn503AndPaymentInProgress409() {
		UUID orderOne = placedOrder(this.customerId, this.token, 10);
		String key503 = "idem-503-" + UUID.randomUUID();

		EntityExchangeResult<String> timeout = this.orders.pay(orderOne, "tok_timeout", key503, this.token);
		assertThat(timeout.getStatus().value()).isEqualTo(503);
		assertThat(idempotencyKeyCount(key503)).isZero();

		EntityExchangeResult<String> recovered = this.orders.pay(orderOne, "tok_visa", key503, this.token);
		assertThat(recovered.getStatus().value()).isEqualTo(202);
		assertThat(recovered.getResponseHeaders().get("Idempotent-Replayed")).isNull();

		UUID orderTwo = placedOrder(this.customerId, this.token, 10);
		String keyFirst = "idem-pending-1-" + UUID.randomUUID();
		String keyConflict = "idem-pending-2-" + UUID.randomUUID();
		assertThat(this.orders.pay(orderTwo, "tok_declined", keyFirst, this.token).getStatus().value()).isEqualTo(202);

		EntityExchangeResult<String> inProgress = this.orders.pay(orderTwo, "tok_visa", keyConflict, this.token);
		assertThat(inProgress.getStatus().value()).isEqualTo(409);
		assertThat(json(inProgress).path("type").asString()).isEqualTo("urn:mangateca:problem:payment-in-progress");
		assertThat(idempotencyKeyCount(keyConflict)).isZero();

		for (EntityExchangeResult<String> delivered : this.webhooks.deliverAll()) {
			assertThat(delivered.getStatus().value()).isEqualTo(200);
		}
		EntityExchangeResult<String> retriedAfterDecline = this.orders.pay(orderTwo, "tok_visa", keyConflict,
				this.token);
		assertThat(retriedAfterDecline.getStatus().value()).isEqualTo(202);
		assertThat(retriedAfterDecline.getResponseHeaders().get("Idempotent-Replayed")).isNull();

		assertNoTokenPersistedInIdempotencyTable("tok_timeout");
		assertNoTokenPersistedInIdempotencyTable("tok_declined");
		assertNoTokenPersistedInIdempotencyTable("tok_visa");
	}

	@Test
	@DisplayName("FR-016 / SC-005: la purga elimina claves tras 1 día, permite reutilizar la clave y no duplica el cobro en pasarela")
	void shouldPurgeExpiredKeysAfter1DayAndAvoidDuplicateGatewayCharge() {
		UUID orderOne = placedOrder(this.customerId, this.token, 10);
		String key = "idem-purge-" + UUID.randomUUID();
		String chargeKey = this.fingerprints.chargeKey(this.customerId, key);
		EntityExchangeResult<String> first = this.orders.pay(orderOne, "tok_visa", key, this.token);
		assertThat(first.getStatus().value()).isEqualTo(202);
		for (EntityExchangeResult<String> delivered : this.webhooks.deliverAll()) {
			assertThat(delivered.getStatus().value()).isEqualTo(200);
		}
		assertThat(this.orderData.status(orderOne)).isEqualTo("PAID");

		UUID orderPending = placedOrder(this.customerId, this.token, 10);
		String pendingKey = "idem-purge-pending-" + UUID.randomUUID();
		String pendingChargeKey = this.fingerprints.chargeKey(this.customerId, pendingKey);
		assertThat(this.orders.pay(orderPending, "tok_pending", pendingKey, this.token).getStatus().value())
			.isEqualTo(202);

		this.clock.advance(Duration.ofDays(1).plusSeconds(1));
		this.jdbc.sql("UPDATE orders SET payment_deadline = :deadline WHERE id = :id")
			.param("deadline", java.sql.Timestamp.from(this.clock.instant().plus(Duration.ofMinutes(15))))
			.param("id", orderPending)
			.update();
		int deleted = this.cleanupService.purgeExpired();
		assertThat(deleted).isEqualTo(2);
		assertThat(idempotencyKeyCount(key)).isZero();
		assertThat(idempotencyKeyCount(pendingKey)).isZero();

		EntityExchangeResult<String> pendingResent = this.orders.pay(orderPending, "tok_pending", pendingKey,
				this.token);
		assertThat(pendingResent.getStatus().value()).isEqualTo(202);
		assertThat(pendingResent.getResponseHeaders().get("Idempotent-Replayed")).isNull();
		assertThat(this.orderData.attempts(orderPending)).hasSize(1);
		assertThat(this.gateway.chargeCount(pendingChargeKey)).isEqualTo(1);

		EntityExchangeResult<String> reusedAfterPurge = this.orders.pay(orderOne, "tok_visa", key, this.token);
		assertThat(reusedAfterPurge.getStatus().value()).isEqualTo(409);
		assertThat(reusedAfterPurge.getResponseHeaders().get("Idempotent-Replayed")).isNull();
		assertThat(json(reusedAfterPurge).path("type").asString())
			.isEqualTo("urn:mangateca:problem:order-status-conflict");
		assertThat(this.gateway.chargeCount(chargeKey)).isEqualTo(1);

		String firstGatewayId = json(first).path("paymentAttempts").get(0).path("gatewayReference").asString();
		assertThat(this.gateway
			.charge(new ChargeRequest(orderOne, com.mangateca.api.catalog.Money.clp(1500), "tok_visa", chargeKey))
			.paymentId()).isEqualTo(firstGatewayId);
		assertThat(this.gateway.chargeCount(chargeKey)).isEqualTo(1);
	}

	@Test
	@DisplayName("FR-016: con mangateca.payments.idempotency.cleanup-enabled=false el job no se registra en test")
	void shouldNotRegisterCleanupJobWhenDisabled() {
		assertThat(this.context.getEnvironment().getProperty("mangateca.payments.idempotency.cleanup-enabled"))
			.isEqualTo("false");
		assertThat(this.context.getBeanNamesForType(PaymentIdempotencyCleanupJob.class)).isEmpty();
	}

	@Test
	@DisplayName("H24: purga más de 1000 claves expiradas en múltiples lotes preservando claves vigentes")
	void shouldPurgeMoreThanOneThousandExpiredKeysAcrossBatches() {
		UUID customerId = UUID.randomUUID();
		Instant now = this.clock.instant();
		java.sql.Timestamp staleTs = java.sql.Timestamp.from(now.minus(Duration.ofDays(2)));
		byte[] fp = new byte[32];
		for (int i = 0; i < 1250; i++) {
			this.jdbc.sql("""
					INSERT INTO payment_idempotency_keys
					  (customer_id, idempotency_key, fingerprint, status, response_status, response_body, created_at, locked_at)
					VALUES (:c, :k, :fp, 'COMPLETED', 202, '{}', :ts, :ts)
					""")
				.param("c", customerId)
				.param("k", "batch-key-" + i)
				.param("fp", fp)
				.param("ts", staleTs)
				.update();
		}
		this.jdbc.sql("""
				INSERT INTO payment_idempotency_keys
				  (customer_id, idempotency_key, fingerprint, status, response_status, response_body, created_at, locked_at)
				VALUES (:c, 'active-key', :fp, 'COMPLETED', 202, '{}', :ts, :ts)
				""")
			.param("c", customerId)
			.param("fp", fp)
			.param("ts", java.sql.Timestamp.from(now.minus(Duration.ofHours(1))))
			.update();

		int deleted = this.cleanupService.purgeExpired();

		assertThat(deleted).isEqualTo(1250);
		assertThat(idempotencyKeyCount("active-key")).isEqualTo(1);
	}

	// --- helpers ---

	private UUID placedOrder(UUID buyerId, String buyerToken, int stock) {
		UUID productId = CartTestData.publishedProduct(this.catalog, this.inventory, "Manga-" + UUID.randomUUID(),
				1500, stock);
		UUID cartId = this.jdbc.sql("SELECT id FROM carts WHERE customer_id = :c")
			.param("c", buyerId)
			.query(UUID.class)
			.optional()
			.orElseGet(() -> this.carts.cart(buyerId));
		this.carts.line(cartId, productId, 1, 1);
		EntityExchangeResult<String> placed = this.orders.place(5490L, validAddress(), buyerToken);
		assertThat(placed.getStatus().value()).isEqualTo(201);
		JsonNode node = json(placed);
		return UUID.fromString(node.path("id").asString());
	}

	private long idempotencyKeyCount(String key) {
		return this.jdbc.sql("SELECT COUNT(*) FROM payment_idempotency_keys WHERE idempotency_key = :k")
			.param("k", key)
			.query(Long.class)
			.single();
	}

	private void assertNoTokenPersistedInIdempotencyTable(String forbiddenToken) {
		List<Map<String, Object>> rows = this.jdbc.sql("SELECT response_body FROM payment_idempotency_keys")
			.query()
			.listOfRows();
		for (Map<String, Object> row : rows) {
			Object body = row.get("response_body");
			if (body != null) {
				assertThat(body.toString()).doesNotContain(forbiddenToken);
			}
		}
	}

}
