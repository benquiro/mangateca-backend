package com.mangateca.api.review;

import static com.mangateca.api.review.support.ReviewClient.json;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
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

/** 023 US3: el autor edita, borra y lista sus reseñas (FR-007 a FR-010). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class MyReviewsIT {

	private static final Instant NOW = Instant.parse("2026-11-12T15:00:00Z");

	private static final Instant TEN = Instant.parse("2026-11-10T12:00:00Z");

	private static final String STATUS_CONFLICT = "urn:mangateca:problem:review-status-conflict";

	private static final String UNAVAILABLE = "urn:mangateca:problem:review-product-unavailable";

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
	@DisplayName("US3-1: PUT reemplaza calificación y comentario, fija editedAt, conserva createdAt y mueve el promedio")
	void shouldEditOwnReview() {
		UUID id = this.reviews.review(this.product, this.ana, 3, "Normal", TEN);

		EntityExchangeResult<String> result = this.client.update(id,
				Map.of("rating", 5, "comment", "Mejor de lo que esperaba"), token(this.ana));

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode body = json(result);
		assertThat(body.path("rating").asInt()).isEqualTo(5);
		assertThat(body.path("comment").asString()).isEqualTo("Mejor de lo que esperaba");
		assertThat(Instant.parse(body.path("editedAt").asString())).isEqualTo(NOW);
		assertThat(Instant.parse(body.path("createdAt").asString())).isEqualTo(TEN);
		assertThat(productRating().path("average").decimalValue()).isEqualByComparingTo(new BigDecimal("5.0"));

		EntityExchangeResult<String> withoutComment = this.client.update(id, Map.of("rating", 4), token(this.ana));

		assertThat(withoutComment.getStatus().value()).isEqualTo(200);
		assertThat(json(withoutComment).has("comment")).isFalse();
		assertThat(this.reviews.row(id).get("comment")).isNull();
		assertThat(productRating().path("average").decimalValue()).isEqualByComparingTo(new BigDecimal("4.0"));
	}

	@Test
	@DisplayName("Una calificación con decimales (4.5) responde 400 y no se trunca a 4")
	void shouldRejectDecimalRating() {
		UUID id = this.reviews.review(this.product, this.ana, 3, "Normal", TEN);

		EntityExchangeResult<String> result = this.client.update(id, Map.of("rating", 4.5), token(this.ana));

		assertThat(result.getStatus().value()).as(result.getResponseBody()).isEqualTo(400);
		assertThat(this.reviews.row(id).get("rating")).isEqualTo(3);
	}

	@Test
	@DisplayName("US3-2: DELETE responde 204, la reseña desaparece, el resumen baja y se puede reseñar de nuevo")
	void shouldDeleteOwnReviewAndAllowANewOne() {
		UUID id = this.reviews.review(this.product, this.ana, 3, null, TEN);
		this.orders.order(this.ana, this.reviews.email(this.ana),
				com.mangateca.api.order.domain.OrderStatus.DELIVERED, TEN, TEN, Map.of(this.product, 1),
				Map.of(this.product, 5000L), Map.of(this.product, "Berserk 1"));

		EntityExchangeResult<String> result = this.client.delete(id, token(this.ana));

		assertThat(result.getStatus().value()).isEqualTo(204);
		assertThat(this.reviews.exists(id)).isFalse();
		assertThat(productRating().path("count").asInt()).isZero();
		EntityExchangeResult<String> again = this.client.create(Map.of("productId", this.product, "rating", 5),
				token(this.ana));
		assertThat(again.getStatus().value()).isEqualTo(201);
	}

	@Test
	@DisplayName("US3-3: la reseña de otro cliente o inexistente responde 404 «Recurso no encontrado.» sin cambios")
	void shouldHideOtherCustomersReviews() {
		UUID id = this.reviews.review(this.product, this.ana, 3, "Normal", TEN);
		Map<String, Object> before = this.reviews.row(id);

		List<EntityExchangeResult<String>> results = List.of(
				this.client.update(id, Map.of("rating", 1), token(this.ben)),
				this.client.delete(id, token(this.ben)),
				this.client.update(UUID.randomUUID(), Map.of("rating", 1), token(this.ben)),
				this.client.delete(UUID.randomUUID(), token(this.ben)));

		for (EntityExchangeResult<String> result : results) {
			assertThat(result.getStatus().value()).isEqualTo(404);
			assertThat(json(result).path("detail").asString()).isEqualTo("Recurso no encontrado.");
		}
		assertThat(this.reviews.row(id)).isEqualTo(before);
	}

	@Test
	@DisplayName("US3-4: una reseña oculta no se edita (409 status-conflict) pero sí se borra, y luego se puede crear otra")
	void shouldNotEditHiddenButAllowDelete() {
		UUID admin = this.reviews.admin("Admin");
		UUID id = this.reviews.hiddenReview(this.product, this.ana, 2, "Mala", TEN, "Lenguaje ofensivo", admin, NOW);
		Map<String, Object> before = this.reviews.row(id);

		EntityExchangeResult<String> edit = this.client.update(id, Map.of("rating", 5), token(this.ana));

		assertThat(edit.getStatus().value()).isEqualTo(409);
		assertThat(json(edit).path("type").asString()).isEqualTo(STATUS_CONFLICT);
		assertThat(this.reviews.row(id)).isEqualTo(before);

		assertThat(this.client.delete(id, token(this.ana)).getStatus().value()).isEqualTo(204);
		this.orders.order(this.ana, this.reviews.email(this.ana),
				com.mangateca.api.order.domain.OrderStatus.DELIVERED, TEN, TEN, Map.of(this.product, 1),
				Map.of(this.product, 5000L), Map.of(this.product, "Berserk 1"));
		EntityExchangeResult<String> created = this.client.create(Map.of("productId", this.product, "rating", 4),
				token(this.ana));
		assertThat(created.getStatus().value()).isEqualTo(201);
		assertThat(json(created).path("status").asString()).isEqualTo("VISIBLE");
	}

	@Test
	@DisplayName("US3-5: con el producto UNPUBLISHED, PUT responde 409 product-unavailable y DELETE 204")
	void shouldNotEditWhenProductIsUnpublished() {
		UUID id = this.reviews.review(this.product, this.ana, 3, "Normal", TEN);
		this.jdbc.sql("UPDATE products SET status = 'UNPUBLISHED' WHERE id = :id").param("id", this.product).update();
		Map<String, Object> before = this.reviews.row(id);

		EntityExchangeResult<String> edit = this.client.update(id, Map.of("rating", 5), token(this.ana));

		assertThat(edit.getStatus().value()).isEqualTo(409);
		assertThat(json(edit).path("type").asString()).isEqualTo(UNAVAILABLE);
		assertThat(this.reviews.row(id)).isEqualTo(before);
		assertThat(this.client.delete(id, token(this.ana)).getStatus().value()).isEqualTo(204);
	}

	@Test
	@DisplayName("US3-6: GET /users/me/reviews lista solo las propias, de la más reciente a la más antigua, paginadas")
	void shouldListOwnReviewsNewestFirst() {
		UUID admin = this.reviews.admin("Admin");
		UUID second = this.catalog.product("Berserk 2", this.publisher).status(PublicationStatus.PUBLISHED).insert();
		UUID third = this.catalog.product("Berserk 3", this.publisher)
			.status(PublicationStatus.UNPUBLISHED)
			.coverUrl("https://covers.example/berserk-3.jpg")
			.insert();
		this.reviews.review(this.product, this.ana, 5, "Excelente", Instant.parse("2026-11-01T12:00:00Z"));
		this.reviews.editedReview(second, this.ana, 4, null, Instant.parse("2026-11-02T12:00:00Z"),
				Instant.parse("2026-11-03T12:00:00Z"));
		this.reviews.hiddenReview(third, this.ana, 1, "Mala", Instant.parse("2026-11-04T12:00:00Z"),
				"Lenguaje ofensivo", admin, Instant.parse("2026-11-05T12:00:00Z"));
		this.reviews.review(this.product, this.ben, 2, "De otro", Instant.parse("2026-11-06T12:00:00Z"));

		EntityExchangeResult<String> result = this.client.myReviews("", token(this.ana));

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode body = json(result);
		JsonNode content = body.path("content");
		assertThat(content.findValuesAsString("productTitle")).containsExactly("Berserk 3", "Berserk 2", "Berserk 1");
		assertThat(content.findValuesAsString("coverUrl")).containsExactly("https://covers.example/berserk-3.jpg",
				"https://covers.example/cover.jpg", "https://covers.example/cover.jpg");
		assertThat(body.path("page").path("totalElements").asInt()).isEqualTo(3);
		JsonNode hidden = content.get(0);
		assertThat(hidden.path("status").asString()).isEqualTo("HIDDEN");
		assertThat(hidden.path("hiddenReason").asString()).isEqualTo("Lenguaje ofensivo");
		assertThat(hidden.path("productId").asString()).isEqualTo(third.toString());
		assertThat(hidden.has("hiddenBy")).isFalse();
		assertThat(hidden.has("hiddenAt")).isFalse();
		assertThat(content.get(1).has("editedAt")).isTrue();
		assertThat(content.get(1).has("comment")).isFalse();
		assertThat(content.get(2).path("status").asString()).isEqualTo("VISIBLE");
		assertThat(content.get(2).has("hiddenReason")).isFalse();
		assertThat(content.get(2).has("editedAt")).isFalse();

		JsonNode firstPage = json(this.client.myReviews("size=2", token(this.ana)));
		JsonNode secondPage = json(this.client.myReviews("size=2&page=1", token(this.ana)));
		assertThat(firstPage.path("content")).hasSize(2);
		assertThat(secondPage.path("content")).hasSize(1);
	}

	@Test
	@DisplayName("FR-001 / FR-010: token ADMIN → 403 y sin token → 401 en GET, PUT y DELETE")
	void shouldRequireCustomerRole() {
		UUID id = this.reviews.review(this.product, this.ana, 3, "Normal", TEN);
		String admin = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "admin@example.com");

		assertThat(this.client.myReviews("", admin).getStatus().value()).isEqualTo(403);
		assertThat(this.client.update(id, Map.of("rating", 1), admin).getStatus().value()).isEqualTo(403);
		assertThat(this.client.delete(id, admin).getStatus().value()).isEqualTo(403);
		assertThat(this.client.myReviews("", null).getStatus().value()).isEqualTo(401);
		assertThat(this.client.update(id, Map.of("rating", 1), null).getStatus().value()).isEqualTo(401);
		assertThat(this.client.delete(id, null).getStatus().value()).isEqualTo(401);
		assertThat(((Number) this.reviews.row(id).get("rating")).intValue()).isEqualTo(3);
	}

	private JsonNode productRating() {
		return json(this.client.exchange(HttpMethod.GET, "/api/v1/products/" + this.product, null, null))
			.path("rating");
	}

	private String token(UUID customer) {
		return this.tokens.token(customer.toString(), List.of("CUSTOMER"), this.reviews.email(customer));
	}

}
