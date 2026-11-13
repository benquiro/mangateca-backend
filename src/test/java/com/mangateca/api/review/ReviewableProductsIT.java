package com.mangateca.api.review;

import static com.mangateca.api.review.support.ReviewClient.json;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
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
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.review.support.ReviewClient;
import com.mangateca.api.review.support.ReviewTestData;
import tools.jackson.databind.JsonNode;

/** 023 US5: el cliente ve los productos publicados que recibió y aún no reseñó (FR-023). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class ReviewableProductsIT {

	private static final Instant NOW = Instant.parse("2026-11-12T15:00:00Z");

	private static final Instant D1 = Instant.parse("2026-10-01T12:00:00Z");

	private static final Instant D2 = Instant.parse("2026-10-05T12:00:00Z");

	private static final Instant D4 = Instant.parse("2026-10-10T12:00:00Z");

	private static final Instant D5 = Instant.parse("2026-10-12T12:00:00Z");

	private static final Duration DELIVERY = Duration.ofDays(2);

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MutableClock clock;

	@Autowired
	private ReviewTestData reviews;

	private ReviewClient client;

	private OrderTestData orders;

	private CatalogTestData catalog;

	private UUID publisher;

	private UUID ana;

	private UUID productA;

	private UUID productB;

	private UUID productC;

	@BeforeEach
	void setUp() {
		this.clock.set(NOW);
		this.client = new ReviewClient(this.restClient);
		this.orders = new OrderTestData(this.jdbc);
		this.catalog = new CatalogTestData(this.jdbc);
		clearAll();
		this.publisher = this.catalog.publisher("Editorial " + UUID.randomUUID());
		this.productA = published("A");
		this.productB = published("B");
		this.productC = published("C");
		this.ana = this.reviews.customer("Ana");
	}

	@AfterEach
	void tearDown() {
		clearAll();
	}

	private void clearAll() {
		this.reviews.clear();
		this.orders.clear();
		this.catalog.clear();
	}

	@Test
	@DisplayName("US5-1: devuelve los recibidos y no reseñados, el de entrega más reciente primero, con una entrada por producto")
	void shouldListReceivedAndUnreviewedProducts() {
		deliver(this.ana, D1, this.productA);
		deliver(this.ana, D2, this.productB);
		deliver(this.ana, D4, this.productB);
		deliver(this.ana, D5, this.productC);
		this.reviews.review(this.productA, this.ana, 5, null, D1);

		EntityExchangeResult<String> result = this.client.reviewableProducts("", token(this.ana));

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode body = json(result);
		JsonNode content = body.path("content");
		assertThat(content.findValuesAsString("title")).containsExactly("C", "B");
		assertThat(content.findValuesAsString("productId")).containsExactly(this.productC.toString(),
				this.productB.toString());
		assertThat(content.get(0).path("coverUrl").asString()).isNotBlank();
		assertThat(Instant.parse(content.get(0).path("lastDeliveredAt").asString())).isEqualTo(D5.plus(DELIVERY));
		assertThat(Instant.parse(content.get(1).path("lastDeliveredAt").asString())).isEqualTo(D4.plus(DELIVERY));
		assertThat(body.path("page").path("totalElements").asInt()).isEqualTo(2);

		JsonNode first = json(this.client.reviewableProducts("size=1", token(this.ana)));
		JsonNode second = json(this.client.reviewableProducts("size=1&page=1", token(this.ana)));
		assertThat(first.path("content").get(0).path("title").asString()).isEqualTo("C");
		assertThat(second.path("content").get(0).path("title").asString()).isEqualTo("B");
		assertThat(second.path("page").path("totalElements").asInt()).isEqualTo(2);
	}

	@Test
	@DisplayName("US5-2: un producto despublicado no aparece y no cuenta en el total")
	void shouldHideUnpublishedProducts() {
		deliver(this.ana, D2, this.productB);
		deliver(this.ana, D5, this.productC);
		this.jdbc.sql("UPDATE products SET status = 'UNPUBLISHED' WHERE id = :id").param("id", this.productB).update();

		JsonNode body = json(this.client.reviewableProducts("", token(this.ana)));

		assertThat(body.path("content").findValuesAsString("title")).containsExactly("C");
		assertThat(body.path("page").path("totalElements").asInt()).isEqualTo(1);
	}

	@Test
	@DisplayName("US5-3: un producto solo en órdenes PAID o SHIPPED no aparece")
	void shouldIgnoreProductsThatWereNotDelivered() {
		UUID productD = published("D");
		order(this.ana, OrderStatus.PAID, D1, productD);
		order(this.ana, OrderStatus.SHIPPED, D2, productD);

		JsonNode body = json(this.client.reviewableProducts("", token(this.ana)));

		assertThat(body.path("content")).isEmpty();
		assertThat(body.path("page").path("totalElements").asInt()).isZero();
	}

	@Test
	@DisplayName("Los productos recibidos por otro cliente no aparecen")
	void shouldOnlyListTheCallersPurchases() {
		UUID ben = this.reviews.customer("Ben");
		deliver(ben, D5, this.productC);
		deliver(this.ana, D1, this.productA);

		JsonNode body = json(this.client.reviewableProducts("", token(this.ana)));

		assertThat(body.path("content").findValuesAsString("title")).containsExactly("A");
	}

	@Test
	@DisplayName("FR-024: tras reseñar un producto deja de aparecer y tras borrar la reseña vuelve")
	void shouldReflectReviewsImmediately() {
		deliver(this.ana, D5, this.productC);

		EntityExchangeResult<String> created = this.client.create(Map.of("productId", this.productC, "rating", 4),
				token(this.ana));
		assertThat(created.getStatus().value()).isEqualTo(201);
		assertThat(json(this.client.reviewableProducts("", token(this.ana))).path("content")).isEmpty();

		UUID reviewId = UUID.fromString(json(created).path("id").asString());
		assertThat(this.client.delete(reviewId, token(this.ana)).getStatus().value()).isEqualTo(204);
		assertThat(json(this.client.reviewableProducts("", token(this.ana))).path("content").findValuesAsString("title"))
			.containsExactly("C");
	}

	@Test
	@DisplayName("Token ADMIN → 403 y sin token → 401")
	void shouldRequireCustomerRole() {
		String admin = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "admin@example.com");

		assertThat(this.client.reviewableProducts("", admin).getStatus().value()).isEqualTo(403);
		assertThat(this.client.reviewableProducts("", null).getStatus().value()).isEqualTo(401);
	}

	private UUID published(String title) {
		return this.catalog.product(title, this.publisher).status(PublicationStatus.PUBLISHED).insert();
	}

	/** Orden DELIVERED pagada en {@code paidAt}; el cambio a DELIVERED queda en {@code paidAt + 2 días}. */
	private void deliver(UUID customer, Instant paidAt, UUID... products) {
		order(customer, OrderStatus.DELIVERED, paidAt, products);
	}

	private void order(UUID customer, OrderStatus status, Instant paidAt, UUID... products) {
		Map<UUID, Integer> quantities = new LinkedHashMap<>();
		Map<UUID, Long> prices = new LinkedHashMap<>();
		Map<UUID, String> titles = new LinkedHashMap<>();
		for (UUID product : products) {
			quantities.put(product, 1);
			prices.put(product, 5000L);
			titles.put(product, "Producto");
		}
		this.orders.order(customer, this.reviews.email(customer), status, paidAt.minus(Duration.ofHours(1)), paidAt,
				quantities, prices, titles);
	}

	private String token(UUID customer) {
		return this.tokens.token(customer.toString(), List.of("CUSTOMER"), this.reviews.email(customer));
	}

}
