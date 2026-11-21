package com.mangateca.api.review;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.persistence.EntityManagerFactory;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.catalog.support.QueryCounter;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.review.support.ReviewClient;
import com.mangateca.api.review.support.ReviewTestData;
import tools.jackson.databind.JsonNode;

/**
 * Feature 025 US2-5: el resumen de calificaciones se cachea por producto y se invalida con cada escritura de reseñas
 * (crear, editar, borrar, ocultar, mostrar) sin tocar la caché del catálogo. Contexto propio con la caché activada.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@TestPropertySource(properties = { "spring.cache.type=caffeine",
		"spring.jpa.properties.hibernate.generate_statistics=true" })
class ProductRatingsCacheIT {

	private static final Instant NOW = Instant.parse("2026-11-12T15:00:00Z");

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

	@Autowired
	private CacheManager cacheManager;

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	private ReviewClient client;

	private OrderTestData orders;

	private CatalogTestData catalog;

	private QueryCounter queries;

	private UUID product;

	private UUID admin;

	@BeforeEach
	void setUp() {
		this.clock.set(NOW);
		this.client = new ReviewClient(this.restClient);
		this.orders = new OrderTestData(this.jdbc);
		this.catalog = new CatalogTestData(this.jdbc);
		this.queries = new QueryCounter(this.entityManagerFactory);
		clearAll();
		this.product = this.catalog.product("Berserk 1", this.catalog.publisher("Editorial " + UUID.randomUUID()))
			.status(PublicationStatus.PUBLISHED)
			.authors(this.catalog.author("Miura"))
			.genres(this.catalog.genre("Seinen"))
			.insert();
		this.admin = this.reviews.admin("Moderadora");
	}

	@AfterEach
	void tearDown() {
		clearAll();
	}

	private void clearAll() {
		this.reviews.clear();
		this.orders.clear();
		this.catalog.clear();
		this.cacheManager.getCacheNames().forEach(name -> this.cacheManager.getCache(name).clear());
	}

	@Test
	@DisplayName("US2-5: crear, editar, ocultar, mostrar y borrar una reseña cambian el resumen del detalle y del listado en la lectura siguiente")
	void shouldReflectEveryReviewChangeInDetailAndListing() {
		UUID ana = this.reviews.customer("Ana");
		UUID beto = this.reviews.customer("Beto");
		received(ana);
		received(beto);
		assertSummary(0, null);

		UUID anaReview = UUID.fromString(json(this.client.create(Map.of("productId", this.product, "rating", 4),
				customerToken(ana))).path("id").asString());
		assertSummary(1, "4.0");

		UUID betoReview = UUID.fromString(json(this.client.create(Map.of("productId", this.product, "rating", 2),
				customerToken(beto))).path("id").asString());
		assertSummary(2, "3.0");

		this.client.update(anaReview, Map.of("rating", 5), customerToken(ana));
		assertSummary(2, "3.5");

		this.client.changeStatus(betoReview, Map.of("status", "HIDDEN", "reason", "Spam"), adminToken());
		assertSummary(1, "5.0");

		this.client.changeStatus(betoReview, Map.of("status", "VISIBLE"), adminToken());
		assertSummary(2, "3.5");

		this.client.delete(anaReview, customerToken(ana));
		assertSummary(1, "2.0");
	}

	@Test
	@DisplayName("US2-5: sin cambios, la segunda lectura del detalle y del listado no consulta la base")
	void shouldServeRatingsFromCacheWhenNothingChanges() {
		UUID ana = this.reviews.customer("Ana");
		this.reviews.review(this.product, ana, 4, "Buena", NOW.minusSeconds(60));
		String detail = "/api/v1/products/" + this.product;
		get(detail);
		get("/api/v1/products");

		this.queries.reset();
		get(detail);
		get("/api/v1/products");

		assertThat(this.queries.count())
			.as("solo la marca de disponibilidad del listado y de la ficha, nunca cacheada (FR-005)")
			.isEqualTo(2);
	}

	@Test
	@DisplayName("US2-5 / FR-004: un error de reseña (duplicada) no cambia lo que hay en la caché")
	void shouldKeepCachedSummaryWhenReviewWriteFails() {
		UUID ana = this.reviews.customer("Ana");
		received(ana);
		this.client.create(Map.of("productId", this.product, "rating", 4), customerToken(ana));
		String detail = "/api/v1/products/" + this.product;
		String before = get(detail).getResponseBody();

		EntityExchangeResult<String> duplicate = this.client.create(Map.of("productId", this.product, "rating", 1),
				customerToken(ana));

		assertThat(duplicate.getStatus().value()).isEqualTo(409);
		this.queries.reset();
		assertThat(get(detail).getResponseBody()).isEqualTo(before);
		assertThat(this.queries.count()).as("solo la disponibilidad de la ficha (FR-005)").isEqualTo(1);
	}

	private void assertSummary(long count, String average) {
		JsonNode detail = json(get("/api/v1/products/" + this.product)).path("rating");
		assertThat(detail.path("count").asLong()).as("detalle: count").isEqualTo(count);
		JsonNode listed = json(get("/api/v1/products")).path("content").get(0).path("rating");
		assertThat(listed.path("count").asLong()).as("listado: count").isEqualTo(count);
		if (average != null) {
			assertThat(detail.path("average").asDouble()).isEqualTo(Double.parseDouble(average));
			assertThat(listed.path("average").asDouble()).isEqualTo(Double.parseDouble(average));
		}
	}

	private EntityExchangeResult<String> get(String uri) {
		return this.restClient.get().uri(uri).exchange().returnResult(String.class);
	}

	private void received(UUID customer) {
		this.orders.order(customer, this.reviews.email(customer), OrderStatus.DELIVERED, NOW.minusSeconds(86400 * 10),
				NOW.minusSeconds(86400 * 9), Map.of(this.product, 1), Map.of(this.product, 5000L),
				Map.of(this.product, "Berserk 1"));
	}

	private String customerToken(UUID customer) {
		return this.tokens.token(customer.toString(), List.of("CUSTOMER"), this.reviews.email(customer));
	}

	private String adminToken() {
		return this.tokens.token(this.admin.toString(), List.of("ADMIN"), this.reviews.email(this.admin));
	}

	private static JsonNode json(EntityExchangeResult<String> result) {
		return ReviewClient.json(result);
	}

}
