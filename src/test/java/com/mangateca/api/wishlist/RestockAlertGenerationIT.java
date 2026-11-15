package com.mangateca.api.wishlist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.CatalogProducts;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.StockReplenished;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.application.lifecycle.OrderCancellationService;
import com.mangateca.api.order.application.lifecycle.OrderExpirationService;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.wishlist.support.WishlistClient;
import com.mangateca.api.wishlist.support.WishlistTestData;

/** 024 US3: cada paso de 0 a ≥ 1 del stock genera un único aviso por cliente que desea el producto (FR-009 a FR-012, FR-014). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class RestockAlertGenerationIT {

	private static final Instant NOW = Instant.parse("2026-11-13T15:00:00Z");

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MutableClock clock;

	@Autowired
	private WishlistTestData wishlist;

	@Autowired
	private OrderExpirationService expiration;

	@Autowired
	private OrderCancellationService cancellation;

	@Autowired
	private ApplicationEventPublisher publisher;

	@Autowired
	private TransactionTemplate transaction;

	@MockitoSpyBean
	private CatalogProducts catalogProducts;

	private WishlistClient client;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private OrderTestData orders;

	private UUID publisherId;

	private UUID adminId;

	private UUID ana;

	private UUID bruno;

	private UUID carla;

	@BeforeEach
	void setUp() {
		this.clock.set(NOW);
		this.client = new WishlistClient(this.restClient);
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		this.orders = new OrderTestData(this.jdbc);
		clearAll();
		this.publisherId = this.catalog.publisher("Editorial " + UUID.randomUUID());
		this.adminId = this.wishlist.admin("admin@example.com");
		this.ana = this.wishlist.customer("ana@example.com");
		this.bruno = this.wishlist.customer("bruno@example.com");
		this.carla = this.wishlist.customer("carla@example.com");
	}

	@AfterEach
	void tearDown() {
		clearAll();
	}

	private void clearAll() {
		this.orders.clear();
		this.wishlist.clear();
		this.catalog.clear();
	}

	private UUID soldOut(PublicationStatus status) {
		UUID id = this.catalog.product("P " + UUID.randomUUID(), this.publisherId).status(status).insert();
		this.inventory.stock(id, 0, 0);
		return id;
	}

	private void adjust(UUID product, int delta, String reason, long version) {
		String token = this.tokens.token(this.adminId.toString(), List.of("ADMIN"), this.wishlist.email(this.adminId));
		EntityExchangeResult<String> result = this.client.exchange(org.springframework.http.HttpMethod.POST,
				"/api/v1/admin/products/" + product + "/stock-movements", """
						{"delta":%d,"reason":"%s","version":%d}""".formatted(delta, reason, version), token);
		assertThat(result.getStatus().value()).isEqualTo(201);
	}

	private void settle() {
		this.wishlist.awaitReplenishmentsCompleted(NOW);
	}

	@Test
	@DisplayName("US3-1: un ajuste +5 desde 0 deja un aviso por cliente con la versión y el instante del ajuste, sin leer; quien no lo desea no recibe nada (US3-7)")
	void shouldGenerateOneAlertPerWisher() {
		UUID product = soldOut(PublicationStatus.PUBLISHED);
		this.wishlist.item(this.ana, product, NOW);
		this.wishlist.item(this.bruno, product, NOW);

		adjust(product, 5, "RESTOCK", 0);
		settle();

		for (UUID customer : List.of(this.ana, this.bruno)) {
			assertThat(this.wishlist.alerts(customer)).singleElement().satisfies(alert -> {
				assertThat(alert.get("product_id")).isEqualTo(product);
				assertThat(((Number) alert.get("stock_version")).longValue()).isEqualTo(1L);
				assertThat(((Timestamp) alert.get("created_at")).toInstant()).isEqualTo(NOW);
				assertThat(alert.get("read")).isEqualTo(false);
			});
		}
		assertThat(this.wishlist.alerts(this.carla)).isEmpty();
	}

	@Test
	@WithMockUser(roles = "CUSTOMER")
	@DisplayName("US3-2: la reposición por cancelación de una orden genera el aviso")
	void shouldGenerateAlertWhenAnOrderIsCancelled() {
		UUID product = soldOut(PublicationStatus.PUBLISHED);
		this.wishlist.item(this.ana, product, NOW);
		UUID order = this.orders.order(this.bruno, "bruno@example.com", OrderStatus.PENDING_PAYMENT, NOW,
				Map.of(product, 2), Map.of(product, 1000L));

		this.cancellation.cancel(this.bruno, order);
		settle();

		assertThat(this.wishlist.alerts(this.ana)).singleElement()
			.satisfies(alert -> assertThat(((Number) alert.get("stock_version")).longValue()).isEqualTo(1L));
	}

	@Test
	@DisplayName("US3-2: la reposición por expiración de una orden genera el aviso")
	void shouldGenerateAlertWhenAnOrderExpires() {
		UUID product = soldOut(PublicationStatus.PUBLISHED);
		this.wishlist.item(this.ana, product, NOW);
		this.orders.order(this.bruno, "bruno@example.com", OrderStatus.PENDING_PAYMENT, NOW, Map.of(product, 2),
				Map.of(product, 1000L));
		this.clock.advance(Duration.ofMinutes(31));

		this.expiration.expireDue();
		settle();

		assertThat(this.wishlist.alerts(this.ana)).hasSize(1);
	}

	@Test
	@DisplayName("US3-3: un producto con 3 unidades que recibe un ajuste no genera avisos")
	void shouldNotGenerateWhenStockWasNotZero() {
		UUID product = this.catalog.product("Con stock", this.publisherId).status(PublicationStatus.PUBLISHED).insert();
		this.inventory.stock(product, 3, 1);
		this.wishlist.item(this.ana, product, NOW);

		adjust(product, 5, "RESTOCK", 1);
		settle();

		assertThat(this.wishlist.alerts(this.ana)).isEmpty();
	}

	@Test
	@DisplayName("US3-4 y US3-5: tras un aviso, otra reposición sin agotarse no genera otro; agotarse y reponer genera el segundo")
	void shouldGenerateAgainOnlyAfterSellingOut() {
		UUID product = soldOut(PublicationStatus.PUBLISHED);
		this.wishlist.item(this.ana, product, NOW);
		adjust(product, 5, "RESTOCK", 0);
		settle();
		adjust(product, 3, "RESTOCK", 1);
		settle();

		assertThat(this.wishlist.alerts(this.ana)).hasSize(1);

		adjust(product, -8, "LOSS", 2);
		adjust(product, 5, "RESTOCK", 3);
		settle();

		assertThat(this.wishlist.alerts(this.ana)).extracting(alert -> ((Number) alert.get("stock_version")).longValue())
			.containsExactly(1L, 4L);
	}

	@Test
	@DisplayName("US3-6: reponer un producto UNPUBLISHED no genera avisos")
	void shouldNotGenerateForUnpublishedProduct() {
		UUID product = soldOut(PublicationStatus.UNPUBLISHED);
		this.wishlist.item(this.ana, product, NOW);

		adjust(product, 5, "RESTOCK", 0);
		settle();

		assertThat(this.wishlist.alerts(this.ana)).isEmpty();
	}

	@Test
	@DisplayName("US3-8: quien quitó el producto de su lista antes de la reposición no recibe aviso")
	void shouldNotNotifyWhoRemovedTheProduct() {
		UUID product = soldOut(PublicationStatus.PUBLISHED);
		this.wishlist.item(this.ana, product, NOW);
		this.wishlist.item(this.bruno, product, NOW);
		String token = this.tokens.token(this.ana.toString(), List.of("CUSTOMER"), this.wishlist.email(this.ana));
		assertThat(this.client.remove(product, token).getStatus().value()).isEqualTo(204);

		adjust(product, 5, "RESTOCK", 0);
		settle();

		assertThat(this.wishlist.alerts(this.ana)).isEmpty();
		assertThat(this.wishlist.alerts(this.bruno)).hasSize(1);
	}

	@Test
	@DisplayName("Edge: una lista llena no impide recibir avisos")
	void shouldNotifyCustomersWithAFullList() {
		UUID product = soldOut(PublicationStatus.PUBLISHED);
		this.wishlist.fill(this.ana, 99);
		this.wishlist.item(this.ana, product, NOW);
		assertThat(this.wishlist.countItems(this.ana)).isEqualTo(100);

		adjust(product, 5, "RESTOCK", 0);
		settle();

		assertThat(this.wishlist.alerts(this.ana)).hasSize(1);
	}

	@Test
	@DisplayName("FR-011: procesar el mismo StockReplenished otra vez no duplica los avisos")
	void shouldBeIdempotentOnRetries() {
		UUID product = soldOut(PublicationStatus.PUBLISHED);
		this.wishlist.item(this.ana, product, NOW);
		this.wishlist.item(this.bruno, product, NOW);
		adjust(product, 5, "RESTOCK", 0);
		settle();

		for (int i = 0; i < 2; i++) {
			this.transaction.executeWithoutResult(
					status -> this.publisher.publishEvent(new StockReplenished(product, 1L, NOW)));
		}
		settle();

		assertThat(this.wishlist.alerts(this.ana)).hasSize(1);
		assertThat(this.wishlist.alerts(this.bruno)).hasSize(1);
	}

	@Test
	@DisplayName("FR-012: si el generador falla, el ajuste ya respondió 201, el stock cambió y no hay avisos; la publicación queda sin completar")
	void shouldKeepTheAdjustmentWhenTheGeneratorFails() {
		UUID product = soldOut(PublicationStatus.PUBLISHED);
		this.wishlist.item(this.ana, product, NOW);
		doThrow(new IllegalStateException("fallo simulado")).when(this.catalogProducts).findSaleInfoById(any());

		try {
			adjust(product, 5, "RESTOCK", 0);

			verify(this.catalogProducts, timeout(10_000)).findSaleInfoById(any());
			assertThat(((Number) this.inventory.findStock(product).orElseThrow().get("quantity")).intValue())
				.isEqualTo(5);
			assertThat(this.wishlist.alerts(this.ana)).isEmpty();
			assertThat(this.jdbc.sql("""
					SELECT count(*) FROM event_publication
					WHERE event_type LIKE '%StockReplenished' AND completion_date IS NULL""")
				.query(Long.class)
				.single()).isPositive();
		}
		finally {
			this.wishlist.deleteReplenishmentPublications(NOW);
		}
	}

}
