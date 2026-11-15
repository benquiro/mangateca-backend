package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static com.mangateca.api.order.support.OrderClient.validAddress;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.application.lifecycle.OrderExpirationService;
import com.mangateca.api.order.application.payment.GatewayPayment;
import com.mangateca.api.order.application.payment.GatewayPaymentStatus;
import com.mangateca.api.order.application.payment.PaymentGateway;
import com.mangateca.api.order.application.payment.PaymentGatewayUnavailableException;
import com.mangateca.api.order.application.payment.PaymentNotificationCleanupService;
import com.mangateca.api.order.payment.SimulatedNotification;
import com.mangateca.api.order.payment.SimulatedNotificationQueue;
import com.mangateca.api.order.payment.WebhookSigner;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.order.support.PaymentNotificationClient;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;

/**
 * US4: deduplicación, desorden, desconocidos, fallos transitorios y aprobación tardía en webhooks (FR-008, FR-009,
 * FR-024…FR-027, FR-042, SC-003, SC-007).
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class PaymentWebhookIT {

	private static final String EMAIL = "cliente@example.com";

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
	private OrderExpirationService expirationService;

	@Autowired
	private PaymentNotificationCleanupService notificationCleanupService;

	@MockitoSpyBean
	private PaymentGateway gateway;

	private OrderClient orders;

	private PaymentNotificationClient webhooks;

	private OrderTestData orderData;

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
		this.adminToken = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "admin@example.com");
	}

	@Test
	@DisplayName("US4-1 / SC-003: reentregar la misma notificación 5 veces → 200, 1 APPLIED + 4 DUPLICATE, 1 APPROVED y 1 cambio a PAID")
	void shouldDeduplicateRepeatedWebhookDeliveries() {
		UUID orderId = placedOrder(publishedProduct(1200, 5), 1);
		String paymentId = startPayment(orderId, "tok_visa");
		SimulatedNotification first = this.notificationQueue.drain().getFirst();

		for (int i = 0; i < 5; i++) {
			EntityExchangeResult<String> res = this.webhooks.deliver(first);
			assertThat(res.getStatus().value()).isEqualTo(200);
			this.clock.advance(Duration.ofMillis(1));
		}

		assertThat(this.orderData.status(orderId)).isEqualTo("PAID");
		assertThat(this.orderData.attempts(orderId)).singleElement()
			.satisfies(row -> assertThat(row.get("result")).isEqualTo("APPROVED"));
		assertThat(statusChanges(orderId)).hasSize(2);
		List<Map<String, Object>> notifications = this.orderData.notifications(paymentId);
		assertThat(notifications).hasSize(5);
		assertThat(notifications.stream().map(n -> n.get("outcome").toString()).toList()).containsExactly("APPLIED",
				"DUPLICATE", "DUPLICATE", "DUPLICATE", "DUPLICATE");
	}

	@Test
	@DisplayName("US4-2: una notificación posterior sobre un intento APPROVED o DECLINED nunca lo hace retroceder, aunque la pasarela diga PENDING")
	void shouldIgnoreNotificationsAfterAttemptReachedFinalState() {
		UUID paidOrder = placedOrder(publishedProduct(1000, 5), 1);
		String paidPaymentId = startPayment(paidOrder, "tok_visa");
		this.webhooks.deliverAll().forEach(r -> assertThat(r.getStatus().value()).isEqualTo(200));

		UUID declinedOrder = placedOrder(publishedProduct(1000, 5), 1);
		String declinedPaymentId = startPayment(declinedOrder, "tok_declined");
		this.webhooks.deliverAll().forEach(r -> assertThat(r.getStatus().value()).isEqualTo(200));

		try {
			doReturn(Optional.of(new GatewayPayment(paidPaymentId, GatewayPaymentStatus.PENDING))).when(this.gateway)
				.findPayment(paidPaymentId);
			doReturn(Optional.of(new GatewayPayment(declinedPaymentId, GatewayPaymentStatus.PENDING))).when(this.gateway)
				.findPayment(declinedPaymentId);

			this.clock.advance(Duration.ofMillis(1));
			assertThat(this.webhooks.postSigned(paidPaymentId, "req-stale-paid").getStatus().value()).isEqualTo(200);
			assertThat(this.webhooks.postSigned(declinedPaymentId, "req-stale-declined").getStatus().value())
				.isEqualTo(200);
		}
		finally {
			doCallRealMethod().when(this.gateway).findPayment(anyString());
		}

		assertThat(this.orderData.status(paidOrder)).isEqualTo("PAID");
		assertThat(this.orderData.attempts(paidOrder)).singleElement()
			.satisfies(row -> assertThat(row.get("result")).isEqualTo("APPROVED"));
		assertThat(this.orderData.notifications(paidPaymentId).getLast().get("outcome")).isEqualTo("DUPLICATE");

		assertThat(this.orderData.status(declinedOrder)).isEqualTo("PENDING_PAYMENT");
		assertThat(this.orderData.attempts(declinedOrder)).singleElement()
			.satisfies(row -> assertThat(row.get("result")).isEqualTo("DECLINED"));
		assertThat(this.orderData.notifications(declinedPaymentId).getLast().get("outcome")).isEqualTo("DUPLICATE");
	}

	@Test
	@DisplayName("US4-3: notificación de pago desconocido → 200 y fila UNKNOWN sin attempt asociado")
	void shouldRecordUnknownPaymentNotificationAs200() {
		String unknownId = "sim_unknown_" + UUID.randomUUID();

		EntityExchangeResult<String> res = this.webhooks.postSigned(unknownId, "req-unknown-1");

		assertThat(res.getStatus().value()).isEqualTo(200);
		assertThat(this.orderData.notifications(unknownId)).singleElement().satisfies(row -> {
			assertThat(row.get("outcome")).isEqualTo("UNKNOWN");
			assertThat(row.get("payment_attempt_id")).isNull();
		});
	}

	@Test
	@DisplayName("US4-4: tok_duplicate_webhook genera dos notificaciones con x-request-id distinto → APPLIED + DUPLICATE y PAID una vez")
	void shouldDeduplicateTokDuplicateWebhook() {
		UUID orderId = placedOrder(publishedProduct(2000, 5), 1);
		String paymentId = startPayment(orderId, "tok_duplicate_webhook");

		List<SimulatedNotification> pending = this.notificationQueue.drain();
		assertThat(pending).hasSize(2);
		assertThat(pending.get(0).requestId()).isNotEqualTo(pending.get(1).requestId());
		for (SimulatedNotification notification : pending) {
			assertThat(this.webhooks.deliver(notification).getStatus().value()).isEqualTo(200);
			this.clock.advance(Duration.ofMillis(1));
		}

		assertThat(this.orderData.status(orderId)).isEqualTo("PAID");
		assertThat(this.orderData.attempts(orderId)).singleElement()
			.satisfies(row -> assertThat(row.get("result")).isEqualTo("APPROVED"));
		assertThat(this.orderData.notifications(paymentId).stream().map(n -> n.get("outcome").toString()).toList())
			.containsExactly("APPLIED", "DUPLICATE");
	}

	@Test
	@DisplayName("FR-026: cuerpo JSON malformado o incongruente con firma válida → 400 sin registrar notificación")
	void shouldRejectMalformedOrMismatchedBodyWithValidSignature() {
		String paymentId = "sim_" + UUID.randomUUID();
		Instant ts = this.clock.instant();

		EntityExchangeResult<String> badJson = this.webhooks.postSigned(paymentId, "req-bad-1", ts, "{no-es-json");
		EntityExchangeResult<String> mismatchedId = this.webhooks.postSigned(paymentId, "req-bad-2", ts,
				PaymentNotificationClient.defaultBody("sim_otro"));
		EntityExchangeResult<String> wrongType = this.webhooks.postSignedWithQueryType(paymentId, "req-bad-3",
				"merchant_order", ts, PaymentNotificationClient.defaultBody(paymentId));

		assertThat(badJson.getStatus().value()).isEqualTo(400);
		assertThat(mismatchedId.getStatus().value()).isEqualTo(400);
		assertThat(wrongType.getStatus().value()).isEqualTo(400);
		assertThat(this.orderData.notifications(paymentId)).isEmpty();
	}

	@Test
	@DisplayName("FR-027: findPayment caído → 503 sin cambiar la orden ni registrar notificación; al volver se aplica")
	void shouldReturn503WithoutChangesWhenFindPaymentIsUnavailable() {
		UUID orderId = placedOrder(publishedProduct(1500, 5), 1);
		String paymentId = startPayment(orderId, "tok_visa");
		SimulatedNotification notification = this.notificationQueue.drain().getFirst();

		try {
			doThrow(new PaymentGatewayUnavailableException()).when(this.gateway).findPayment(paymentId);
			EntityExchangeResult<String> failed = this.webhooks.deliver(notification);
			assertThat(failed.getStatus().value()).isEqualTo(503);
		}
		finally {
			doCallRealMethod().when(this.gateway).findPayment(paymentId);
		}

		assertThat(this.orderData.status(orderId)).isEqualTo("PENDING_PAYMENT");
		assertThat(this.orderData.attempts(orderId)).singleElement()
			.satisfies(row -> assertThat(row.get("result")).isEqualTo("PENDING"));
		assertThat(this.orderData.notifications(paymentId)).isEmpty();

		assertThat(this.webhooks.deliver(notification).getStatus().value()).isEqualTo(200);
		assertThat(this.orderData.status(orderId)).isEqualTo("PAID");
		assertThat(this.orderData.notifications(paymentId)).hasSize(1);
	}

	@Test
	@DisplayName("FR-009 / SC-007 / FR-042: aprobación tardía tras expirar, cancelar cliente o cancelar admin → APPROVED + Refund LATE_APPROVAL y detalle admin")
	void shouldRefundLateApprovalAfterCancellationReasonsAndExposeInAdminDetail() {
		// 1) Expiración
		UUID expiredOrder = placedOrder(publishedProduct(1500, 5), 2);
		String expiredPaymentId = startPayment(expiredOrder, "tok_visa");
		// Mientras sigue pendiente, el detalle admin expone el intento PENDING (FR-042)
		JsonNode pendingAdmin = json(this.orders.adminGet(expiredOrder, this.adminToken));
		assertThat(pendingAdmin.path("paymentAttempts")).singleElement()
			.satisfies(attempt -> assertThat(attempt.path("result").asString()).isEqualTo("PENDING"));

		this.clock.advance(Duration.ofMinutes(31));
		assertThat(this.expirationService.expireDue()).isEqualTo(1);
		assertThat(this.orderData.status(expiredOrder)).isEqualTo("CANCELLED");

		this.notificationQueue.drain();
		assertThat(this.webhooks.postSigned(expiredPaymentId, "req-late-expired").getStatus().value()).isEqualTo(200);
		assertLateApprovalRefund(expiredOrder, expiredPaymentId, 6990L, "EXPIRED");

		// 2) Cancelación del cliente
		UUID customerCancelled = placedOrder(publishedProduct(1800, 5), 1);
		String customerPaymentId = startPayment(customerCancelled, "tok_visa");
		assertThat(this.orders.cancel(customerCancelled, this.token).getStatus().value()).isEqualTo(200);
		assertThat(this.webhooks.deliverAll()).singleElement()
			.satisfies(r -> assertThat(r.getStatus().value()).isEqualTo(200));
		assertLateApprovalRefund(customerCancelled, customerPaymentId, 5790L, "CUSTOMER");

		// 3) Cancelación de administrador mientras estaba PENDING_PAYMENT
		UUID adminCancelled = placedOrder(publishedProduct(2200, 5), 1);
		String adminPaymentId = startPayment(adminCancelled, "tok_visa");
		assertThat(this.orders
			.adminCancel(adminCancelled, "PENDING_PAYMENT", "Cancelación tienda", this.adminToken)
			.getStatus()
			.value()).isEqualTo(200);
		assertThat(this.webhooks.deliverAll()).singleElement()
			.satisfies(r -> assertThat(r.getStatus().value()).isEqualTo(200));
		assertLateApprovalRefund(adminCancelled, adminPaymentId, 6190L, "ADMIN");
	}

	@Test
	@DisplayName("FR-009: si gateway.refund falla en aprobación tardía → 503 y rollback completo sin registrar notificación")
	void shouldRollbackLateApprovalWhenRefundFails() {
		UUID orderId = placedOrder(publishedProduct(1500, 5), 1);
		String paymentId = startPayment(orderId, "tok_visa");
		assertThat(this.orders.cancel(orderId, this.token).getStatus().value()).isEqualTo(200);
		SimulatedNotification notification = this.notificationQueue.drain().getFirst();

		try {
			doThrow(new PaymentGatewayUnavailableException()).when(this.gateway).refund(any());
			EntityExchangeResult<String> failed = this.webhooks.deliver(notification);
			assertThat(failed.getStatus().value()).isEqualTo(503);
		}
		finally {
			doCallRealMethod().when(this.gateway).refund(any());
		}

		assertThat(this.orderData.status(orderId)).isEqualTo("CANCELLED");
		assertThat(this.orderData.attempts(orderId)).singleElement()
			.satisfies(row -> assertThat(row.get("result")).isEqualTo("PENDING"));
		assertThat(this.orderData.refunds(orderId)).isEmpty();
		assertThat(this.orderData.notifications(paymentId)).isEmpty();

		assertThat(this.webhooks.deliver(notification).getStatus().value()).isEqualTo(200);
		assertLateApprovalRefund(orderId, paymentId, 5490L, "CUSTOMER");
	}

	@Test
	@DisplayName("Concurrencia: notificación y expiración simultáneas dejan orden consistente y stock liberado a lo sumo una vez")
	void shouldSerializeNotificationAndExpirationConcurrently() throws Exception {
		UUID productId = publishedProduct(1500, 3);
		UUID orderId = placedOrder(productId, 2);
		assertThat(stock(productId)).isEqualTo(1);
		String paymentId = startPayment(orderId, "tok_visa");
		SimulatedNotification notification = this.notificationQueue.drain().getFirst();

		this.clock.advance(Duration.ofMinutes(31));
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch go = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Future<EntityExchangeResult<String>> webhookFuture = pool.submit(() -> {
				ready.countDown();
				assertThat(go.await(5, TimeUnit.SECONDS)).isTrue();
				return this.webhooks.postSigned(paymentId, notification.requestId());
			});
			Future<Integer> expireFuture = pool.submit(() -> {
				ready.countDown();
				assertThat(go.await(5, TimeUnit.SECONDS)).isTrue();
				return this.expirationService.expireDue();
			});
			assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
			go.countDown();

			assertThat(webhookFuture.get(5, TimeUnit.SECONDS).getStatus().value()).isEqualTo(200);
			expireFuture.get(5, TimeUnit.SECONDS);
		}
		finally {
			pool.shutdownNow();
		}

		String finalStatus = this.orderData.status(orderId);
		assertThat(finalStatus).isIn("PAID", "CANCELLED");
		if ("PAID".equals(finalStatus)) {
			assertThat(stock(productId)).isEqualTo(1);
			assertThat(this.orderData.refunds(orderId)).isEmpty();
		}
		else {
			assertThat(stock(productId)).isEqualTo(3);
			assertLateApprovalRefund(orderId, paymentId, 6990L, "EXPIRED");
		}
	}

	@Test
	@DisplayName("Concurrencia: dos entregas simultáneas de la misma notificación producen una APPLIED y una DUPLICATE")
	void shouldProcessConcurrentIdenticalNotificationsExactlyOnce() throws Exception {
		UUID orderId = placedOrder(publishedProduct(1500, 5), 1);
		String paymentId = startPayment(orderId, "tok_visa");
		SimulatedNotification notification = this.notificationQueue.drain().getFirst();
		Instant ts = this.clock.instant();
		String body = notification.body();

		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch go = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Future<EntityExchangeResult<String>> first = pool.submit(() -> {
				ready.countDown();
				assertThat(go.await(5, TimeUnit.SECONDS)).isTrue();
				return this.webhooks.postSigned(paymentId, "req-concurrent-1", ts, body);
			});
			Future<EntityExchangeResult<String>> second = pool.submit(() -> {
				ready.countDown();
				assertThat(go.await(5, TimeUnit.SECONDS)).isTrue();
				return this.webhooks.postSigned(paymentId, "req-concurrent-2", ts, body);
			});
			assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
			go.countDown();

			assertThat(first.get(5, TimeUnit.SECONDS).getStatus().value()).isEqualTo(200);
			assertThat(second.get(5, TimeUnit.SECONDS).getStatus().value()).isEqualTo(200);
		}
		finally {
			pool.shutdownNow();
		}

		assertThat(this.orderData.status(orderId)).isEqualTo("PAID");
		assertThat(statusChanges(orderId)).hasSize(2);
		assertThat(this.orderData.notifications(paymentId).stream().map(n -> n.get("outcome").toString()).toList())
			.containsExactlyInAnyOrder("APPLIED", "DUPLICATE");
	}

	@Test
	@DisplayName("H28: purga en lotes de 1000 notificaciones con más de 30 días conservando las recientes")
	void purgesNotificationsOlderThanRetentionInBatches() {
		Instant now = this.clock.instant();
		java.sql.Timestamp expiredTs = java.sql.Timestamp.from(now.minus(Duration.ofDays(31)));
		java.sql.Timestamp freshTs = java.sql.Timestamp.from(now.minus(Duration.ofDays(10)));

		this.jdbc.sql("""
				INSERT INTO payment_notifications
				  (id, request_id, gateway_payment_id, payment_attempt_id, outcome, received_at)
				SELECT gen_random_uuid(), 'req-batch-' || g, 'sim_batch_' || g, NULL, 'UNKNOWN', :ts
				FROM generate_series(1, 1250) AS g
				""").param("ts", expiredTs).update();
		this.jdbc.sql("""
				INSERT INTO payment_notifications
				  (id, request_id, gateway_payment_id, payment_attempt_id, outcome, received_at)
				VALUES (gen_random_uuid(), 'req-fresh-keep', 'sim_fresh_keep', NULL, 'UNKNOWN', :ts)
				""").param("ts", freshTs).update();

		int deleted = this.notificationCleanupService.purgeExpired();

		assertThat(deleted).isEqualTo(1250);
		assertThat(this.jdbc.sql("SELECT COUNT(*) FROM payment_notifications WHERE request_id LIKE 'req-batch-%'")
			.query(Integer.class)
			.single()).isZero();
		assertThat(this.jdbc.sql("SELECT COUNT(*) FROM payment_notifications WHERE request_id = 'req-fresh-keep'")
			.query(Integer.class)
			.single()).isEqualTo(1);
	}

	// --- helpers ---

	private void assertLateApprovalRefund(UUID orderId, String paymentId, long expectedAmount, String expectedReason) {
		assertThat(this.orderData.status(orderId)).isEqualTo("CANCELLED");
		assertThat(this.orderData.cancellationReason(orderId)).isEqualTo(expectedReason);
		assertThat(this.orderData.attempts(orderId)).singleElement()
			.satisfies(row -> assertThat(row.get("result")).isEqualTo("APPROVED"));
		assertThat(this.orderData.refunds(orderId)).singleElement().satisfies(refund -> {
			assertThat(refund.get("reason")).isEqualTo("LATE_APPROVAL");
			assertThat(((Number) refund.get("amount")).longValue()).isEqualTo(expectedAmount);
		});
		assertThat(this.orderData.notifications(paymentId)).singleElement()
			.satisfies(n -> assertThat(n.get("outcome")).isEqualTo("APPLIED"));
		JsonNode adminDetail = json(this.orders.adminGet(orderId, this.adminToken));
		assertThat(adminDetail.path("refund").path("reason").asString()).isEqualTo("LATE_APPROVAL");
		assertThat(adminDetail.path("refund").path("amount").asLong()).isEqualTo(expectedAmount);
		assertThat(adminDetail.path("refund").path("paymentGatewayReference").asString()).isEqualTo(paymentId);
	}

	private String startPayment(UUID orderId, String paymentToken) {
		EntityExchangeResult<String> res = this.orders.pay(orderId, paymentToken,
				"idem-" + UUID.randomUUID(), this.token);
		assertThat(res.getStatus().value()).isEqualTo(202);
		return json(res).path("paymentAttempts").get(0).path("gatewayReference").asString();
	}

	private UUID publishedProduct(long price, int stock) {
		return CartTestData.publishedProduct(this.catalog, this.inventory, "Manga " + UUID.randomUUID(), price, stock);
	}

	private UUID placedOrder(UUID productId, int quantity) {
		UUID cartId = this.jdbc.sql("SELECT id FROM carts WHERE customer_id = :c")
			.param("c", this.customerId)
			.query(UUID.class)
			.optional()
			.orElseGet(() -> this.carts.cart(this.customerId));
		this.carts.line(cartId, productId, quantity, 1);
		long unitPrice = this.jdbc.sql("SELECT price FROM products WHERE id = :id")
			.param("id", productId)
			.query(Long.class)
			.single();
		EntityExchangeResult<String> placed = this.orders.place(unitPrice * quantity + 3990L, validAddress(),
				this.token);
		assertThat(placed.getStatus().value()).isEqualTo(201);
		return UUID.fromString(json(placed).path("id").asString());
	}

	private int stock(UUID productId) {
		return this.jdbc.sql("SELECT quantity FROM stock_levels WHERE product_id = :id")
			.param("id", productId)
			.query(Integer.class)
			.single();
	}

	private List<Map<String, Object>> statusChanges(UUID orderId) {
		return this.jdbc.sql("SELECT status FROM order_status_changes WHERE order_id = :id ORDER BY sequence")
			.param("id", orderId)
			.query()
			.listOfRows();
	}

}
