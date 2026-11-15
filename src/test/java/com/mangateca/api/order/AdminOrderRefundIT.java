package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static com.mangateca.api.order.support.OrderClient.validAddress;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.application.payment.ChargeAccepted;
import com.mangateca.api.order.application.payment.GatewayPayment;
import com.mangateca.api.order.application.payment.GatewayPaymentStatus;
import com.mangateca.api.order.application.payment.PaymentGateway;
import com.mangateca.api.order.application.payment.PaymentGatewayUnavailableException;
import com.mangateca.api.order.payment.SimulatedNotificationQueue;
import com.mangateca.api.order.payment.WebhookSigner;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.order.support.PaymentNotificationClient;
import java.util.Optional;

/**
 * 008 US1 «La pasarela falla al reembolsar» (FR-005, FR-016, research R4): 503 y la orden sigue PAID, sin reembolso,
 * sin el cambio en el historial y con su stock apartado.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class AdminOrderRefundIT {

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

	@MockitoBean
	private PaymentGateway gateway;

	private OrderClient client;

	private PaymentNotificationClient webhooks;

	private OrderTestData orders;

	private CartTestData carts;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	@BeforeEach
	void setUp() {
		this.mutableClock.set(Instant.now());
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
	@DisplayName("US1 escenario «La pasarela falla al reembolsar»: 503; la orden sigue PAID sin reembolso, sin cambio en el historial y con el stock apartado")
	void shouldKeepPaidOrderWhenRefundFails() {
		given(this.gateway.charge(any())).willReturn(new ChargeAccepted("pay-ref-1"));
		given(this.gateway.findPayment("pay-ref-1"))
			.willReturn(Optional.of(new GatewayPayment("pay-ref-1", GatewayPaymentStatus.APPROVED)));
		given(this.gateway.refund(any(), any(), any())).willThrow(new PaymentGatewayUnavailableException());
		UUID customer = UUID.randomUUID();
		String customerToken = this.tokens.token(customer.toString(), List.of("CUSTOMER"), "ana@example.com");
		String adminToken = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "x-admin@example.com");
		UUID productP = CartTestData.publishedProduct(this.catalog, this.inventory, "P " + UUID.randomUUID(), 1000, 7);
		UUID productQ = CartTestData.publishedProduct(this.catalog, this.inventory, "Q " + UUID.randomUUID(), 1000, 4);
		UUID cart = this.carts.cart(customer);
		this.carts.line(cart, productP, 2, 1);
		this.carts.line(cart, productQ, 1, 2);
		EntityExchangeResult<String> placed = this.client.place(6990, validAddress(), customerToken);
		UUID orderId = UUID.fromString(json(placed).path("id").asString());
		assertThat(this.client.pay(orderId, "tok_visa", customerToken).getStatus().value()).isEqualTo(202);
		assertThat(this.webhooks.postSigned("pay-ref-1", "req-refund-1").getStatus().value()).isEqualTo(200);
		int history = this.orders.statusChanges(orderId).size();

		EntityExchangeResult<String> result = this.client.adminCancel(orderId, "PAID", "Pedido fraudulento",
				adminToken);

		assertThat(result.getStatus().value()).isEqualTo(503);
		assertThat(json(result).path("type").asString())
			.isEqualTo("urn:mangateca:problem:payment-gateway-unavailable");
		assertThat(this.orders.status(orderId)).isEqualTo("PAID");
		assertThat(this.orders.cancellationReason(orderId)).isNull();
		assertThat(this.orders.refunds(orderId)).isEmpty();
		assertThat(this.orders.statusChanges(orderId)).hasSize(history);
		assertThat(stock(productP)).isEqualTo(5);
		assertThat(stock(productQ)).isEqualTo(3);
		assertThat(this.orders.movements(productP, "RELEASE")).isEmpty();
		assertThat(this.orders.movements(productQ, "RELEASE")).isEmpty();
	}

	private int stock(UUID productId) {
		return ((Number) this.inventory.findStock(productId).orElseThrow().get("quantity")).intValue();
	}

}
