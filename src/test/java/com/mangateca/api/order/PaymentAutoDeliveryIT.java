package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static com.mangateca.api.order.support.OrderClient.validAddress;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.payment.SimulatedNotificationDeliverer;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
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

/**
 * US5-6: entrega automática local del simulador sin {@code webhook-url} ni entrega manual en la prueba (FR-033,
 * FR-034, SC-006).
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "mangateca.payments.simulator.auto-deliver=true",
				"mangateca.payments.simulator.delivery-delay=PT0.1S" })
@AutoConfigureRestTestClient
class PaymentAutoDeliveryIT {

	private static final String EMAIL = "auto-deliver@example.com";

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MutableClock clock;

	@MockitoSpyBean
	private SimulatedNotificationDeliverer deliverer;

	private OrderClient orders;

	private OrderTestData orderData;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private CartTestData carts;

	private UUID customerId;

	private String token;

	@BeforeEach
	void setUp() {
		this.clock.set(Instant.now());
		this.orders = new OrderClient(this.restClient);
		this.orderData = new OrderTestData(this.jdbc);
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		this.carts = new CartTestData(this.jdbc);
		this.orderData.clear();
		this.carts.clear();
		this.catalog.clear();
		this.customerId = UUID.randomUUID();
		this.token = this.tokens.token(this.customerId.toString(), List.of("CUSTOMER"), EMAIL);
	}

	@Test
	@DisplayName("US5-6: con auto-deliver=true y sin webhook-url la notificación se entrega al puerto local y confirma PAID")
	void shouldAutoDeliverWebhookToLocalServerPort() throws Exception {
		UUID productId = CartTestData.publishedProduct(this.catalog, this.inventory, "Manga Auto", 1500, 5);
		this.carts.line(this.carts.cart(this.customerId), productId, 2, 1);
		EntityExchangeResult<String> placed = this.orders.place(3000L, validAddress(), this.token);
		assertThat(placed.getStatus().value()).isEqualTo(201);
		UUID orderId = UUID.fromString(json(placed).path("id").asString());

		CountDownLatch delivered = new CountDownLatch(1);
		doAnswer(invocation -> {
			invocation.callRealMethod();
			delivered.countDown();
			return null;
		}).when(this.deliverer).deliver(any());

		EntityExchangeResult<String> accepted = this.orders.pay(orderId, "tok_ok", "idem-auto-deliver-1", this.token);
		assertThat(accepted.getStatus().value()).isEqualTo(202);
		assertThat(delivered.await(5, TimeUnit.SECONDS)).isTrue();

		assertThat(json(this.orders.get(orderId, this.token)).path("status").asString()).isEqualTo("PAID");
		assertThat(this.orderData.status(orderId)).isEqualTo("PAID");
		assertThat(this.orderData.attempts(orderId)).singleElement()
			.satisfies(row -> assertThat(row.get("result")).isEqualTo("APPROVED"));
	}

}
