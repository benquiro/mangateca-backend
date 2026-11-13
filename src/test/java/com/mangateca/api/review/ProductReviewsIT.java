package com.mangateca.api.review;

import static com.mangateca.api.review.support.ReviewClient.json;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.review.support.ReviewClient;
import com.mangateca.api.review.support.ReviewTestData;
import tools.jackson.databind.JsonNode;

/** 023 US2: lectura pública de reseñas y resumen de calificaciones en el catálogo (FR-011 a FR-016). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class ProductReviewsIT {

	private static final Instant NOW = Instant.parse("2026-11-12T15:00:00Z");

	private static final Instant D1 = Instant.parse("2026-11-01T12:00:00Z");

	private static final Instant D2 = Instant.parse("2026-11-02T12:00:00Z");

	private static final Instant D3 = Instant.parse("2026-11-03T12:00:00Z");

	private static final Instant D4 = Instant.parse("2026-11-04T12:00:00Z");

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

	private UUID product;

	private UUID ana;

	private UUID ben;

	private UUID cata;

	private UUID dani;

	@BeforeEach
	void setUp() {
		this.clock.set(NOW);
		this.client = new ReviewClient(this.restClient);
		this.orders = new OrderTestData(this.jdbc);
		this.catalog = new CatalogTestData(this.jdbc);
		clearAll();
		this.publisher = this.catalog.publisher("Editorial " + UUID.randomUUID());
		this.product = this.catalog.product("Berserk 1", this.publisher).status(PublicationStatus.PUBLISHED).insert();
		this.ana = this.reviews.customer("Ana");
		this.ben = this.reviews.customer("Ben");
		this.cata = this.reviews.customer("Cata");
		this.dani = this.reviews.customer("Dani");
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

	/** P con visibles 5 (Ana), 4 (Ben, editada), 4 (Cata) y una oculta de 1 (Dani). */
	private void seedProductReviews() {
		this.reviews.review(this.product, this.ana, 5, "Excelente", D1);
		this.reviews.editedReview(this.product, this.ben, 4, "Buena", D2, Instant.parse("2026-11-05T12:00:00Z"));
		this.reviews.review(this.product, this.cata, 4, null, D3);
		this.reviews.hiddenReview(this.product, this.dani, 1, "Malísima", D4, "Lenguaje ofensivo",
				this.reviews.admin("Admin"), D4.plusSeconds(60));
	}

	@Test
	@DisplayName("US2-1: el detalle trae rating {average 4.3, count 3, distribution de 5 a 1} sin contar la oculta")
	void shouldShowRatingSummaryInProductDetail() {
		seedProductReviews();

		JsonNode rating = json(get("/api/v1/products/" + this.product)).path("rating");

		assertThat(rating.path("average").decimalValue()).isEqualByComparingTo(new BigDecimal("4.3"));
		assertThat(rating.path("count").asInt()).isEqualTo(3);
		JsonNode distribution = rating.path("distribution");
		assertThat(distribution).hasSize(5);
		int[] expected = { 1, 2, 0, 0, 0 };
		for (int i = 0; i < 5; i++) {
			assertThat(distribution.get(i).path("stars").asInt()).isEqualTo(5 - i);
			assertThat(distribution.get(i).path("count").asInt()).isEqualTo(expected[i]);
		}
	}

	@Test
	@DisplayName("US2-2: el listado y los volúmenes de una serie traen rating {average, count} sin distribution")
	void shouldShowRatingOverviewInListingAndVolumes() {
		UUID series = this.catalog.series("Berserk", "Serie");
		UUID volume = this.catalog.product("Berserk 2", this.publisher)
			.status(PublicationStatus.PUBLISHED)
			.series(series, 1)
			.insert();
		this.reviews.review(volume, this.ana, 5, null, D1);
		this.reviews.review(volume, this.ben, 4, null, D2);
		this.reviews.review(volume, this.cata, 4, null, D3);

		JsonNode listed = findById(json(get("/api/v1/products?size=100")).path("content"), volume);
		JsonNode volumes = findById(json(get("/api/v1/series/" + series + "/volumes")).path("content"), volume);

		for (JsonNode summary : List.of(listed, volumes)) {
			assertThat(summary.path("rating").path("average").decimalValue())
				.isEqualByComparingTo(new BigDecimal("4.3"));
			assertThat(summary.path("rating").path("count").asInt()).isEqualTo(3);
			assertThat(summary.path("rating").has("distribution")).isFalse();
		}
	}

	@Test
	@DisplayName("US2-3: sin reseñas visibles (solo una oculta) el rating trae count 0, sin average y distribución en 0")
	void shouldShowEmptyRatingWhenThereAreNoVisibleReviews() {
		UUID q = this.catalog.product("Sin reseñas", this.publisher).status(PublicationStatus.PUBLISHED).insert();
		this.reviews.hiddenReview(q, this.dani, 1, "Mala", D1, "Motivo", this.reviews.admin("Admin"), D2);

		JsonNode detail = json(get("/api/v1/products/" + q)).path("rating");
		JsonNode listed = findById(json(get("/api/v1/products?size=100")).path("content"), q).path("rating");

		assertThat(detail.path("count").asInt()).isZero();
		assertThat(detail.has("average")).isFalse();
		assertThat(detail.path("distribution")).hasSize(5);
		for (JsonNode star : detail.path("distribution")) {
			assertThat(star.path("count").asInt()).isZero();
		}
		assertThat(listed.path("count").asInt()).isZero();
		assertThat(listed.has("average")).isFalse();
	}

	@Test
	@DisplayName("US2-4: lista solo las visibles, de la más reciente a la más antigua, sin datos del autor, paginada")
	void shouldListVisibleReviewsNewestFirstWithoutAuthorData() {
		seedProductReviews();

		EntityExchangeResult<String> result = this.client.productReviews(this.product, "", null);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode body = json(result);
		JsonNode content = body.path("content");
		assertThat(content).hasSize(3);
		assertThat(content.findValuesAsString("authorDisplayName")).containsExactly("Cata", "Ben", "Ana");
		assertThat(body.path("page").path("totalElements").asInt()).isEqualTo(3);
		JsonNode ben = content.get(1);
		assertThat(ben.path("rating").asInt()).isEqualTo(4);
		assertThat(ben.path("comment").asString()).isEqualTo("Buena");
		assertThat(Instant.parse(ben.path("createdAt").asString())).isEqualTo(D2);
		assertThat(Instant.parse(ben.path("editedAt").asString())).isEqualTo(Instant.parse("2026-11-05T12:00:00Z"));
		assertThat(ben.path("verifiedPurchase").asBoolean()).isTrue();
		assertThat(ben.has("id")).isTrue();
		assertThat(content.get(0).has("editedAt")).isFalse();
		assertThat(content.get(0).has("comment")).isFalse();
		String raw = result.getResponseBody();
		for (UUID author : List.of(this.ana, this.ben, this.cata, this.dani)) {
			assertThat(raw).doesNotContain(author.toString()).doesNotContain(this.reviews.email(author));
		}
		assertThat(raw).doesNotContain("authorId");

		JsonNode first = json(this.client.productReviews(this.product, "size=2", null));
		JsonNode second = json(this.client.productReviews(this.product, "size=2&page=1", null));
		assertThat(first.path("content")).hasSize(2);
		assertThat(second.path("content")).hasSize(1);
	}

	@Test
	@DisplayName("US2-5: sort=rating,desc y rating,asc desempatan por la más reciente")
	void shouldSortByRating() {
		seedProductReviews();

		List<String> desc = json(this.client.productReviews(this.product, "sort=rating,desc", null)).path("content")
			.findValuesAsString("authorDisplayName");
		List<String> asc = json(this.client.productReviews(this.product, "sort=rating,asc", null)).path("content")
			.findValuesAsString("authorDisplayName");

		assertThat(desc).containsExactly("Ana", "Cata", "Ben");
		assertThat(asc).containsExactly("Cata", "Ben", "Ana");
		assertThat(this.client.productReviews(this.product, "sort=helpful,desc", null).getStatus().value())
			.isEqualTo(400);
	}

	@Test
	@DisplayName("US2-6: un producto en DRAFT, UNPUBLISHED o inexistente responde 404")
	void shouldReturnNotFoundForUnavailableProducts() {
		UUID draft = this.catalog.product("Borrador", this.publisher).status(PublicationStatus.DRAFT).insert();
		UUID unpublished = this.catalog.product("Despublicado", this.publisher)
			.status(PublicationStatus.UNPUBLISHED)
			.insert();
		this.reviews.review(unpublished, this.ana, 5, null, D1);

		for (UUID productId : List.of(draft, unpublished, UUID.randomUUID())) {
			assertThat(this.client.productReviews(productId, "", null).getStatus().value()).isEqualTo(404);
		}
	}

	@Test
	@DisplayName("Edge: si el autor cambia su nombre visible, la lista muestra el nombre nuevo")
	void shouldShowCurrentDisplayName() {
		this.reviews.review(this.product, this.ana, 5, null, D1);

		this.reviews.rename(this.ana, "Ana María");

		assertThat(json(this.client.productReviews(this.product, "", null)).path("content")
			.findValuesAsString("authorDisplayName")).containsExactly("Ana María");
	}

	@Test
	@DisplayName("Edge: despublicar y volver a publicar el producto conserva reseñas y resumen")
	void shouldKeepReviewsAcrossUnpublishAndRepublish() {
		seedProductReviews();
		String before = get("/api/v1/products/" + this.product).getResponseBody();

		setProductStatus("UNPUBLISHED");
		assertThat(this.client.productReviews(this.product, "", null).getStatus().value()).isEqualTo(404);
		setProductStatus("PUBLISHED");

		assertThat(json(this.client.productReviews(this.product, "", null)).path("content")).hasSize(3);
		assertThat(get("/api/v1/products/" + this.product).getResponseBody()).isEqualTo(before);
	}

	@Test
	@DisplayName("FR-011: la lista es la misma para anónimos, clientes y administradores")
	void shouldReturnTheSameListForAnyCaller() {
		seedProductReviews();
		String customer = this.tokens.token(this.ana.toString(), List.of("CUSTOMER"), this.reviews.email(this.ana));
		String admin = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "admin@example.com");

		String anonymous = this.client.productReviews(this.product, "", null).getResponseBody();
		EntityExchangeResult<String> asCustomer = this.client.productReviews(this.product, "", customer);
		EntityExchangeResult<String> asAdmin = this.client.productReviews(this.product, "", admin);

		assertThat(asCustomer.getStatus().value()).isEqualTo(200);
		assertThat(asAdmin.getStatus().value()).isEqualTo(200);
		assertThat(asCustomer.getResponseBody()).isEqualTo(anonymous);
		assertThat(asAdmin.getResponseBody()).isEqualTo(anonymous);
	}

	private void setProductStatus(String status) {
		this.jdbc.sql("UPDATE products SET status = :status WHERE id = :id")
			.param("status", status)
			.param("id", this.product)
			.update();
	}

	private EntityExchangeResult<String> get(String uri) {
		return this.client.exchange(HttpMethod.GET, uri, null, null);
	}

	private static JsonNode findById(JsonNode content, UUID id) {
		List<JsonNode> matches = new ArrayList<>();
		content.forEach(node -> {
			if (id.toString().equals(node.path("id").asString())) {
				matches.add(node);
			}
		});
		assertThat(matches).as("producto %s en la respuesta", id).hasSize(1);
		return matches.get(0);
	}

}
