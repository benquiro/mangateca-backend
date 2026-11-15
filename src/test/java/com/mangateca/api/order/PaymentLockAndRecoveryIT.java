package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.application.lifecycle.OrderExpirationService;
import com.mangateca.api.order.application.payment.ChargeRequest;
import com.mangateca.api.order.application.payment.PaymentGateway;
import com.mangateca.api.order.application.payment.RefundRequest;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.payment.SimulatedNotificationQueue;
import com.mangateca.api.order.payment.WebhookSigner;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.order.support.PaymentNotificationClient;
import java.sql.Timestamp;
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
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Tests de aislamiento transaccional fuera de HTTP a pasarela (H09) y reintentos idempotentes tras vencimiento (H23). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class PaymentLockAndRecoveryIT {

	private static final String CUSTOMER_EMAIL = "cliente@mangateca.example";

	private static final String ADMIN_EMAIL = "admin@mangateca.example";

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Autowired
	private MutableClock mutableClock;

	@Autowired
	private SimulatedNotificationQueue notificationQueue;

	@Autowired
	private WebhookSigner signer;

	@Autowired
	private OrderExpirationService orderExpirationService;

	@MockitoSpyBean
	private PaymentGateway gateway;

	private OrderClient client;

	private PaymentNotificationClient webhooks;

	private OrderTestData orders;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private TransactionTemplate requiresNewTx;

	private UUID customerId;

	private String customerToken;

	private String adminToken;

	@BeforeEach
	void setUp() {
		this.mutableClock.set(Instant.parse("2026-11-15T10:00:00Z"));
		this.notificationQueue.drain();
		this.client = new OrderClient(this.restClient);
		this.webhooks = new PaymentNotificationClient(this.restClient, this.notificationQueue, this.signer,
				this.mutableClock);
		this.orders = new OrderTestData(this.jdbc);
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		this.requiresNewTx = new TransactionTemplate(this.transactionManager);
		this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
		this.orders.clear();
		this.catalog.clear();
		this.customerId = UUID.randomUUID();
		this.customerToken = this.tokens.token(this.customerId.toString(), List.of("CUSTOMER"), CUSTOMER_EMAIL);
		this.adminToken = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), ADMIN_EMAIL);
	}

	@Test
	@DisplayName("H09: PaymentGateway.charge corre sin lock FOR UPDATE sobre orders y rechaza en curso inmediatamente")
	void shouldReleaseOrderLockBeforeCallingChargeAndRejectConcurrentPaymentImmediately() throws Exception {
		UUID product = com.mangateca.api.cart.support.CartTestData.publishedProduct(this.catalog, this.inventory,
				"Berserk 01", 1000L, 5);
		UUID orderId = this.orders.order(this.customerId, CUSTOMER_EMAIL, OrderStatus.PENDING_PAYMENT,
				this.mutableClock.instant(), Map.of(product, 1), Map.of(product, 1000L));

		CountDownLatch enteredGateway = new CountDownLatch(1);
		CountDownLatch releaseGateway = new CountDownLatch(1);
		doAnswer(invocation -> {
			ChargeRequest request = invocation.getArgument(0);
			if (request.orderId().equals(orderId)) {
				enteredGateway.countDown();
				if (!releaseGateway.await(5, TimeUnit.SECONDS)) {
					throw new IllegalStateException("timed out waiting to release gateway");
				}
			}
			return invocation.callRealMethod();
		}).when(this.gateway).charge(any());

		try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
			Future<EntityExchangeResult<String>> firstPay = pool
				.submit(() -> this.client.pay(orderId, "tok_visa", "idem-lock-1", this.customerToken));

			assertThat(enteredGateway.await(5, TimeUnit.SECONDS)).isTrue();

			UUID lockedId = this.requiresNewTx.execute(status -> this.jdbc
				.sql("SELECT id FROM orders WHERE id = :id FOR UPDATE NOWAIT")
				.param("id", orderId)
				.query(UUID.class)
				.single());
			assertThat(lockedId).isEqualTo(orderId);

			EntityExchangeResult<String> concurrent = this.client.pay(orderId, "tok_visa", "idem-lock-2",
					this.customerToken);
			assertThat(concurrent.getStatus().value()).isEqualTo(409);
			assertThat(json(concurrent).path("type").asString()).isEqualTo("urn:mangateca:problem:payment-in-progress");

			releaseGateway.countDown();
			EntityExchangeResult<String> firstResult = firstPay.get(5, TimeUnit.SECONDS);
			assertThat(firstResult.getStatus().value()).isEqualTo(202);
		}
		finally {
			releaseGateway.countDown();
		}

		for (EntityExchangeResult<String> delivery : this.webhooks.deliverAll()) {
			assertThat(delivery.getStatus().value()).isEqualTo(200);
		}
		assertThat(this.orders.status(orderId)).isEqualTo("PAID");
	}

	@Test
	@DisplayName("H23: reintento con el mismo chargeKey tras cambiar de estado o vencer el plazo devuelve la orden sin recobrar")
	void shouldReturnOrderWithoutRechargingWhenChargeKeyAlreadyRecordedPastStatusOrDeadline() {
		UUID product = com.mangateca.api.cart.support.CartTestData.publishedProduct(this.catalog, this.inventory,
				"Vagabond 01", 1200L, 5);
		UUID paidOrderId = this.orders.order(this.customerId, CUSTOMER_EMAIL, OrderStatus.PENDING_PAYMENT,
				this.mutableClock.instant(), Map.of(product, 1), Map.of(product, 1200L));

		String firstKey = UUID.randomUUID().toString();
		EntityExchangeResult<String> first = this.client.pay(paidOrderId, "tok_visa", firstKey, this.customerToken);
		assertThat(first.getStatus().value()).isEqualTo(202);
		for (EntityExchangeResult<String> delivery : this.webhooks.deliverAll()) {
			assertThat(delivery.getStatus().value()).isEqualTo(200);
		}
		assertThat(this.orders.status(paidOrderId)).isEqualTo("PAID");

		// Simula caída entre pay() y complete(): la fila HTTP queda IN_PROGRESS abandonada (> 30s)
		this.jdbc.sql("""
				UPDATE payment_idempotency_keys
				SET status = 'IN_PROGRESS', response_status = NULL, response_body = NULL, locked_at = :lockedAt
				WHERE customer_id = :customerId AND idempotency_key = :key
				""")
			.param("lockedAt", Timestamp.from(this.mutableClock.instant()))
			.param("customerId", this.customerId)
			.param("key", firstKey)
			.update();
		this.mutableClock.advance(Duration.ofSeconds(31));
		clearInvocations(this.gateway);

		EntityExchangeResult<String> paidRetry = this.client.pay(paidOrderId, "tok_visa", firstKey, this.customerToken);
		assertThat(paidRetry.getStatus().value()).isEqualTo(202);
		assertThat(json(paidRetry).path("status").asString()).isEqualTo("PAID");
		verify(this.gateway, never()).charge(any());

		UUID overdueOrderId = this.orders.order(this.customerId, CUSTOMER_EMAIL, OrderStatus.PENDING_PAYMENT,
				this.mutableClock.instant(), Map.of(product, 1), Map.of(product, 1200L));
		String overdueKey = "http-overdue-key";
		EntityExchangeResult<String> started = this.client.pay(overdueOrderId, "tok_visa", overdueKey,
				this.customerToken);
		assertThat(started.getStatus().value()).isEqualTo(202);
		assertThat(json(started).path("status").asString()).isEqualTo("PENDING_PAYMENT");

		this.jdbc.sql("""
				UPDATE payment_idempotency_keys
				SET status = 'IN_PROGRESS', response_status = NULL, response_body = NULL, locked_at = :lockedAt
				WHERE customer_id = :customerId AND idempotency_key = :key
				""")
			.param("lockedAt", Timestamp.from(this.mutableClock.instant()))
			.param("customerId", this.customerId)
			.param("key", overdueKey)
			.update();
		this.mutableClock.advance(Duration.ofHours(2));
		clearInvocations(this.gateway);

		EntityExchangeResult<String> overdueRetry = this.client.pay(overdueOrderId, "tok_visa", overdueKey,
				this.customerToken);
		assertThat(overdueRetry.getStatus().value()).isEqualTo(202);
		assertThat(json(overdueRetry).path("status").asString()).isEqualTo("PENDING_PAYMENT");
		assertThat(this.orders.status(overdueOrderId)).isEqualTo("PENDING_PAYMENT");
		verify(this.gateway, never()).charge(any());
	}

	@Test
	@DisplayName("H09: OrderExpirationService limpia intentos REQUESTED huérfanos sin expirar órdenes con plazo vigente")
	void shouldCleanStaleRequestedAttemptWithoutExpiringOrder() {
		UUID product = com.mangateca.api.cart.support.CartTestData.publishedProduct(this.catalog, this.inventory,
				"Monster 01", 1500L, 5);
		UUID orderId = this.orders.order(this.customerId, CUSTOMER_EMAIL, OrderStatus.PENDING_PAYMENT,
				this.mutableClock.instant(), Map.of(product, 1), Map.of(product, 1500L));

		Instant staleAt = this.mutableClock.instant().minus(Duration.ofMinutes(10));
		this.jdbc.sql("""
				INSERT INTO payment_attempts
				  (id, order_id, result, amount, gateway_reference, gateway_idempotency_key, attempted_at, resolved_at)
				VALUES (:id, :orderId, 'REQUESTED', 1500, NULL, 'stale-req-key', :attemptedAt, NULL)
				""")
			.param("id", UUID.randomUUID())
			.param("orderId", orderId)
			.param("attemptedAt", Timestamp.from(staleAt))
			.update();

		this.orderExpirationService.expireDue();

		assertThat(this.orders.status(orderId)).isEqualTo("PENDING_PAYMENT");
		assertThat(this.orders.attempts(orderId)).isEmpty();
	}

	@Test
	@DisplayName("H09: AdminOrderService.cancel ejecuta PaymentGateway.refund sin mantener lock FOR UPDATE sobre orders")
	void shouldReleaseOrderLockBeforeCallingRefundOnAdminCancel() throws Exception {
		UUID product = com.mangateca.api.cart.support.CartTestData.publishedProduct(this.catalog, this.inventory,
				"Akira 01", 2000L, 5);
		UUID orderId = this.orders.order(this.customerId, CUSTOMER_EMAIL, OrderStatus.PAID,
				this.mutableClock.instant(), Map.of(product, 1), Map.of(product, 2000L));

		CountDownLatch enteredRefund = new CountDownLatch(1);
		CountDownLatch releaseRefund = new CountDownLatch(1);
		doAnswer(invocation -> {
			RefundRequest request = invocation.getArgument(0);
			if (request.orderId().equals(orderId)) {
				enteredRefund.countDown();
				if (!releaseRefund.await(5, TimeUnit.SECONDS)) {
					throw new IllegalStateException("timed out waiting to release refund");
				}
			}
			return invocation.callRealMethod();
		}).when(this.gateway).refund(any());

		try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
			Future<EntityExchangeResult<String>> cancelFuture = pool.submit(() -> this.client.adminCancel(orderId,
					"PAID", "Customer requested cancel", this.adminToken));

			assertThat(enteredRefund.await(5, TimeUnit.SECONDS)).isTrue();

			UUID lockedId = this.requiresNewTx.execute(status -> this.jdbc
				.sql("SELECT id FROM orders WHERE id = :id FOR UPDATE NOWAIT")
				.param("id", orderId)
				.query(UUID.class)
				.single());
			assertThat(lockedId).isEqualTo(orderId);

			releaseRefund.countDown();
			EntityExchangeResult<String> cancelled = cancelFuture.get(5, TimeUnit.SECONDS);
			assertThat(cancelled.getStatus().value()).isEqualTo(200);
		}
		finally {
			releaseRefund.countDown();
		}

		assertThat(this.orders.status(orderId)).isEqualTo("CANCELLED");
		assertThat(this.orders.refunds(orderId)).hasSize(1);
	}

}
