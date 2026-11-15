package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static com.mangateca.api.order.support.OrderClient.validAddress;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.Money;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.InventoryReservations;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.application.payment.RefundRequest;
import com.mangateca.api.order.payment.SimulatedNotificationQueue;
import com.mangateca.api.order.payment.SimulatedPaymentGateway;
import com.mangateca.api.order.payment.WebhookSigner;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.order.support.PaymentNotificationClient;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

/** H02: si la transacción revierte después de llamar a {@code gateway.refund}, el reintento reutiliza la clave. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class AdminOrderRefundIdempotencyIT {

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MutableClock mutableClock;

	@Autowired
	private SimulatedNotificationQueue notificationQueue;

	@Autowired
	private WebhookSigner signer;

	@Autowired
	private SimulatedPaymentGateway gateway;

	@MockitoSpyBean
	private InventoryReservations inventoryReservations;

	private OrderClient client;

	private PaymentNotificationClient webhooks;

	private OrderTestData orders;

	private CartTestData carts;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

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
	}

	@Test
	@DisplayName("H02: rollback tras reembolso y reintento de cancelación admin → un único reembolso en pasarela")
	void shouldDeduplicateRefundWhenTransactionRollsBackAfterGatewayCall() {
		UUID customer = UUID.randomUUID();
		String customerToken = this.tokens.token(customer.toString(), List.of("CUSTOMER"), "ana@example.com");
		String adminToken = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "admin@example.com");
		UUID product = CartTestData.publishedProduct(this.catalog, this.inventory, "P " + UUID.randomUUID(), 1000, 5);
		UUID cart = this.carts.cart(customer);
		this.carts.line(cart, product, 2, 1);

		EntityExchangeResult<String> placed = this.client.place(5990, validAddress(), customerToken);
		assertThat(placed.getStatus().value()).isEqualTo(201);
		UUID orderId = UUID.fromString(json(placed).path("id").asString());
		assertThat(this.client.pay(orderId, "tok_ok", customerToken).getStatus().value()).isEqualTo(202);
		assertThat(this.webhooks.deliverAll()).singleElement()
			.satisfies(r -> assertThat(r.getStatus().value()).isEqualTo(200));

		UUID attemptId = (UUID) this.orders.attempts(orderId).getFirst().get("id");
		String expectedKey = RefundRequest
			.forAttempt(orderId, attemptId, "sim_dummy", Money.clp(1))
			.idempotencyKey();

		InventoryReservations targetReservations = AopTestUtils.getTargetObject(this.inventoryReservations);
		try {
			doThrow(new RuntimeException("fallo simulado al liberar stock"))
				.doCallRealMethod()
				.when(targetReservations)
				.release(eq(orderId), any());

			EntityExchangeResult<String> failed = this.client.adminCancel(orderId, "PAID", "Pedido fraudulento",
					adminToken);
			assertThat(failed.getStatus().value()).isEqualTo(500);
		}
		finally {
			reset(targetReservations);
		}

		assertThat(this.orders.status(orderId)).isEqualTo("PAID");
		assertThat(this.orders.refunds(orderId)).isEmpty();
		assertThat(this.gateway.refundCount(expectedKey)).isEqualTo(1);

		EntityExchangeResult<String> retried = this.client.adminCancel(orderId, "PAID", "Pedido fraudulento",
				adminToken);
		assertThat(retried.getStatus().value()).isEqualTo(200);
		assertThat(this.orders.status(orderId)).isEqualTo("CANCELLED");
		assertThat(this.gateway.refundCount(expectedKey)).isEqualTo(1);
		assertThat(this.orders.refunds(orderId)).singleElement()
			.satisfies(row -> assertThat(String.valueOf(row.get("gateway_reference"))).startsWith("sim_"));
		assertThat(this.orders.movements(product, "RELEASE")).hasSize(1);
	}

}
