package com.mangateca.api.order;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.order.support.ReturnTestSupport;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.RestTestClient;

/** 034 US11 (V): autenticación, roles y propiedad del pedido (anti IDOR, el dueño sale del {@code sub}). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class ReturnRequestSecurityIT {

	private static final Instant DELIVERED_AT = Instant.parse("2026-11-01T12:00:00Z");

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MutableClock clock;

	private ReturnTestSupport returns;

	private OrderTestData orders;

	private UUID owner;

	private UUID orderId;

	private String ownerToken;

	private String otherToken;

	private String adminToken;

	private String body;

	@BeforeEach
	void setUp() {
		this.returns = new ReturnTestSupport(new OrderClient(this.restClient), this.jdbc);
		this.orders = new OrderTestData(this.jdbc);
		CartTestData carts = new CartTestData(this.jdbc);
		CatalogTestData catalog = new CatalogTestData(this.jdbc);
		InventoryTestData inventory = new InventoryTestData(this.jdbc);
		this.orders.clear();
		carts.clear();
		catalog.clear();
		this.clock.set(DELIVERED_AT.plus(Duration.ofDays(1)));
		this.owner = UUID.randomUUID();
		this.ownerToken = this.tokens.token(this.owner.toString(), List.of("CUSTOMER"), "ana@example.com");
		this.otherToken = this.tokens.token(UUID.randomUUID().toString(), List.of("CUSTOMER"), "luis@example.com");
		this.adminToken = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "x-admin@example.com");
		UUID product = CartTestData.publishedProduct(catalog, inventory, "A " + UUID.randomUUID(), 1050, 5);
		Instant paidAt = DELIVERED_AT.minus(Duration.ofDays(2));
		this.orderId = this.orders.order(this.owner, "ana@example.com", OrderStatus.DELIVERED,
				paidAt.minus(Duration.ofHours(1)), paidAt, Map.of(product, 2), Map.of(product, 1050L), Map.of());
		this.body = ReturnTestSupport.createBody("DAMAGED", null, Map.of(this.returns.lineIds(this.orderId).get(0), 1));
	}

	@Test
	@DisplayName("crear la solicitud sin token ⇒ 401, con token ADMIN ⇒ 403, y no se crea nada")
	void shouldRequireCustomerToCreate() {
		assertThat(this.returns.create(this.orderId, this.body, null).getStatus().value()).isEqualTo(401);
		assertThat(this.returns.create(this.orderId, this.body, this.adminToken).getStatus().value()).isEqualTo(403);
		assertThat(this.returns.count(this.orderId)).isZero();
	}

	@Test
	@DisplayName("un cliente que no es el dueño del pedido recibe 404 y no se crea nada (anti IDOR)")
	void shouldHideOrderFromOtherCustomers() {
		assertThat(this.returns.create(this.orderId, this.body, this.otherToken).getStatus().value()).isEqualTo(404);
		assertThat(this.returns.count(this.orderId)).isZero();
		assertThat(this.returns.create(this.orderId, this.body, this.ownerToken).getStatus().value()).isEqualTo(201);
	}

	@Test
	@DisplayName("las rutas /admin/return-requests/** sin token ⇒ 401 y con CUSTOMER ⇒ 403, sin efecto")
	void shouldRequireAdminForAdminRoutes() {
		UUID requestId = this.returns.insert(this.orderId, this.owner, "PENDING", 1050,
				Map.of(this.returns.lineIds(this.orderId).get(0), 1), DELIVERED_AT);

		for (String token : new String[] { null, this.ownerToken }) {
			int expected = token == null ? 401 : 403;
			assertThat(this.returns.adminList("", token).getStatus().value()).isEqualTo(expected);
			assertThat(this.returns.adminGet(requestId, token).getStatus().value()).isEqualTo(expected);
			assertThat(this.returns.decide(requestId, "ACCEPTED", null, token).getStatus().value()).isEqualTo(expected);
			assertThat(this.returns.receipt(requestId, token).getStatus().value()).isEqualTo(expected);
		}
		assertThat(this.returns.status(requestId)).isEqualTo("PENDING");
	}

}
