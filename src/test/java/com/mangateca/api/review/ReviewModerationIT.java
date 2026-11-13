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

/** 023 US4: el administrador lista, oculta y vuelve a mostrar reseñas (FR-016 a FR-022). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class ReviewModerationIT {

	private static final Instant NOW = Instant.parse("2026-11-12T15:00:00Z");

	private static final Instant D1 = Instant.parse("2026-11-01T12:00:00Z");

	private static final Instant D2 = Instant.parse("2026-11-02T12:00:00Z");

	private static final Instant D3 = Instant.parse("2026-11-03T12:00:00Z");

	private static final String STATUS_CONFLICT = "urn:mangateca:problem:review-status-conflict";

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

	private UUID admin;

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
		this.admin = this.reviews.admin("Admin");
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
	@DisplayName("US4-1: HIDDEN con motivo recortado guarda administrador y fecha, la quita de lista y resumen y no toca el contenido")
	void shouldHideReview() {
		UUID id = this.reviews.editedReview(this.product, this.ana, 4, "Buena", D1, D2);
		Map<String, Object> before = this.reviews.row(id);

		EntityExchangeResult<String> result = this.client.changeStatus(id,
				Map.of("status", "HIDDEN", "reason", "  Lenguaje ofensivo  "), adminToken());

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode body = json(result);
		assertThat(body.path("status").asString()).isEqualTo("HIDDEN");
		assertThat(body.path("hiddenReason").asString()).isEqualTo("Lenguaje ofensivo");
		assertThat(body.path("hiddenBy").asString()).isEqualTo(this.admin.toString());
		assertThat(Instant.parse(body.path("hiddenAt").asString())).isEqualTo(NOW);
		assertThat(body.path("authorId").asString()).isEqualTo(this.ana.toString());
		assertThat(body.path("authorDisplayName").asString()).isEqualTo("Ana");
		assertThat(body.path("productTitle").asString()).isEqualTo("Berserk 1");
		Map<String, Object> after = this.reviews.row(id);
		for (String column : List.of("rating", "comment", "created_at", "edited_at", "product_id", "author_id")) {
			assertThat(after.get(column)).as(column).isEqualTo(before.get(column));
		}
		assertThat(json(this.client.productReviews(this.product, "", null)).path("content")).isEmpty();
		JsonNode rating = productRating();
		assertThat(rating.path("count").asInt()).isZero();
		assertThat(rating.has("average")).isFalse();
	}

	@Test
	@DisplayName("US4-2: VISIBLE borra los datos de ocultación, reaparece en lista y resumen y el autor ya no ve el motivo")
	void shouldShowReviewAgain() {
		UUID id = this.reviews.hiddenReview(this.product, this.ana, 4, "Buena", D1, "Motivo", this.admin, D2);

		EntityExchangeResult<String> result = this.client.changeStatus(id, Map.of("status", "VISIBLE"), adminToken());

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode body = json(result);
		assertThat(body.path("status").asString()).isEqualTo("VISIBLE");
		for (String field : List.of("hiddenReason", "hiddenBy", "hiddenAt")) {
			assertThat(body.has(field)).as(field).isFalse();
		}
		assertThat(json(this.client.productReviews(this.product, "", null)).path("content")).hasSize(1);
		assertThat(productRating().path("average").decimalValue()).isEqualByComparingTo(new BigDecimal("4.0"));
		JsonNode mine = json(this.client.myReviews("", customerToken())).path("content").get(0);
		assertThat(mine.has("hiddenReason")).isFalse();
	}

	@Test
	@DisplayName("US4-3: ocultar una oculta y mostrar una visible responde 409 status-conflict sin cambios")
	void shouldRejectRepeatedTransitions() {
		UUID hidden = this.reviews.hiddenReview(this.product, this.ana, 4, "Buena", D1, "Motivo", this.admin, D2);
		UUID other = this.reviews.review(this.product, this.reviews.customer("Ben"), 5, null, D1);
		Map<String, Object> hiddenBefore = this.reviews.row(hidden);
		Map<String, Object> visibleBefore = this.reviews.row(other);

		EntityExchangeResult<String> hideAgain = this.client.changeStatus(hidden,
				Map.of("status", "HIDDEN", "reason", "Otro"), adminToken());
		EntityExchangeResult<String> showVisible = this.client.changeStatus(other, Map.of("status", "VISIBLE"),
				adminToken());

		for (EntityExchangeResult<String> result : List.of(hideAgain, showVisible)) {
			assertThat(result.getStatus().value()).isEqualTo(409);
			assertThat(json(result).path("type").asString()).isEqualTo(STATUS_CONFLICT);
			assertThat(json(result).path("detail").asString())
				.isEqualTo("La reseña no admite este cambio en su estado actual.");
		}
		assertThat(this.reviews.row(hidden)).isEqualTo(hiddenBefore);
		assertThat(this.reviews.row(other)).isEqualTo(visibleBefore);
	}

	@Test
	@DisplayName("US4-4: HIDDEN sin motivo, en blanco o de 501 caracteres, y VISIBLE con motivo → 400 errors[reason]")
	void shouldValidateReason() {
		UUID id = this.reviews.review(this.product, this.ana, 4, "Buena", D1);
		List<Map<String, Object>> invalid = List.of(Map.of("status", "HIDDEN"),
				Map.of("status", "HIDDEN", "reason", "   "), Map.of("status", "HIDDEN", "reason", "a".repeat(501)),
				Map.of("status", "VISIBLE", "reason", "x"));

		for (Map<String, Object> body : invalid) {
			EntityExchangeResult<String> result = this.client.changeStatus(id, body, adminToken());
			assertThat(result.getStatus().value()).as(body.toString()).isEqualTo(400);
			assertThat(json(result).path("errors").findValuesAsString("field")).contains("reason");
		}
		assertThat(this.client.changeStatus(id, Map.of("reason", "x"), adminToken()).getStatus().value())
			.isEqualTo(400);
		assertThat(this.reviews.row(id).get("status")).isEqualTo("VISIBLE");
	}

	@Test
	@DisplayName("US4-5: el listado trae todas, de la más reciente a la más antigua, y los filtros se combinan")
	void shouldListAndFilterAllReviews() {
		UUID unpublished = this.catalog.product("Despublicado", this.publisher)
			.status(PublicationStatus.UNPUBLISHED)
			.insert();
		UUID draft = this.catalog.product("Borrador", this.publisher).status(PublicationStatus.DRAFT).insert();
		UUID ben = this.reviews.customer("Ben");
		UUID r1 = this.reviews.review(this.product, this.ana, 4, "Uno", D1);
		UUID r2 = this.reviews.hiddenReview(unpublished, this.ana, 4, "Dos", D2, "Motivo", this.admin, D3);
		UUID r3 = this.reviews.review(draft, ben, 2, "Tres", D3);
		UUID r4 = this.reviews.hiddenReview(this.product, ben, 4, "Cuatro", Instant.parse("2026-11-04T12:00:00Z"),
				"Otro motivo", this.admin, D3);

		EntityExchangeResult<String> all = this.client.adminList("", adminToken());

		assertThat(all.getStatus().value()).isEqualTo(200);
		JsonNode content = json(all).path("content");
		assertThat(ids(content)).containsExactly(r4, r3, r2, r1);
		JsonNode first = content.get(0);
		assertThat(first.path("productId").asString()).isEqualTo(this.product.toString());
		assertThat(first.path("productTitle").asString()).isEqualTo("Berserk 1");
		assertThat(first.path("authorId").asString()).isEqualTo(ben.toString());
		assertThat(first.path("authorDisplayName").asString()).isEqualTo("Ben");
		assertThat(first.path("hiddenReason").asString()).isEqualTo("Otro motivo");
		assertThat(first.path("hiddenBy").asString()).isEqualTo(this.admin.toString());
		assertThat(content.get(1).has("hiddenReason")).isFalse();
		assertThat(content.get(2).path("productTitle").asString()).isEqualTo("Despublicado");
		assertThat(content.get(1).path("productTitle").asString()).isEqualTo("Borrador");

		assertThat(ids(list("productId=" + this.product))).containsExactly(r4, r1);
		assertThat(ids(list("status=HIDDEN"))).containsExactly(r4, r2);
		assertThat(ids(list("rating=4"))).containsExactly(r4, r2, r1);
		assertThat(ids(list("productId=" + this.product + "&status=HIDDEN&rating=4"))).containsExactly(r4);
		assertThat(ids(list("productId=" + this.product + "&status=VISIBLE&rating=2"))).isEmpty();
		JsonNode paged = json(this.client.adminList("size=2", adminToken()));
		assertThat(paged.path("content")).hasSize(2);
		assertThat(paged.path("page").path("totalElements").asInt()).isEqualTo(4);
		assertThat(this.client.adminList("rating=6", adminToken()).getStatus().value()).isEqualTo(400);
		assertThat(this.client.adminList("status=DELETED", adminToken()).getStatus().value()).isEqualTo(400);
	}

	@Test
	@DisplayName("US4-6: token CUSTOMER → 403 y sin token → 401 en el listado y en el cambio de estado")
	void shouldRequireAdminRole() {
		UUID id = this.reviews.review(this.product, this.ana, 4, "Buena", D1);
		Object body = Map.of("status", "HIDDEN", "reason", "x");

		assertThat(this.client.adminList("", customerToken()).getStatus().value()).isEqualTo(403);
		assertThat(this.client.changeStatus(id, body, customerToken()).getStatus().value()).isEqualTo(403);
		assertThat(this.client.adminList("", null).getStatus().value()).isEqualTo(401);
		assertThat(this.client.changeStatus(id, body, null).getStatus().value()).isEqualTo(401);
		assertThat(this.reviews.row(id).get("status")).isEqualTo("VISIBLE");
	}

	@Test
	@DisplayName("US4: cambiar el estado de una reseña inexistente responde 404")
	void shouldReturnNotFoundForUnknownReview() {
		EntityExchangeResult<String> result = this.client.changeStatus(UUID.randomUUID(),
				Map.of("status", "HIDDEN", "reason", "x"), adminToken());

		assertThat(result.getStatus().value()).isEqualTo(404);
		assertThat(json(result).path("detail").asString()).isEqualTo("Recurso no encontrado.");
	}

	@Test
	@DisplayName("Edge: un autor bloqueado conserva su reseña visible y el administrador puede ocultarla")
	void shouldModerateBlockedAuthorsReview() {
		UUID id = this.reviews.review(this.product, this.ana, 4, "Buena", D1);
		this.jdbc.sql("UPDATE users SET enabled = false WHERE id = :id").param("id", this.ana).update();

		assertThat(json(this.client.productReviews(this.product, "", null)).path("content")).hasSize(1);
		EntityExchangeResult<String> result = this.client.changeStatus(id,
				Map.of("status", "HIDDEN", "reason", "Cuenta bloqueada"), adminToken());

		assertThat(result.getStatus().value()).isEqualTo(200);
		assertThat(json(this.client.productReviews(this.product, "", null)).path("content")).isEmpty();
	}

	private JsonNode list(String query) {
		return json(this.client.adminList(query, adminToken())).path("content");
	}

	private static List<UUID> ids(JsonNode content) {
		return content.findValuesAsString("id").stream().map(UUID::fromString).toList();
	}

	private JsonNode productRating() {
		return json(this.client.exchange(HttpMethod.GET, "/api/v1/products/" + this.product, null, null))
			.path("rating");
	}

	private String adminToken() {
		return this.tokens.token(this.admin.toString(), List.of("ADMIN"), this.reviews.email(this.admin));
	}

	private String customerToken() {
		return this.tokens.token(this.ana.toString(), List.of("CUSTOMER"), this.reviews.email(this.ana));
	}

}
