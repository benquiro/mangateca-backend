package com.mangateca.api.review;

import static com.mangateca.api.review.support.ReviewClient.json;
import static org.assertj.core.api.Assertions.assertThat;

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

/** 023 US1: un cliente reseña un producto que recibió (FR-001 a FR-006). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class ReviewCreateIT {

	private static final Instant NOW = Instant.parse("2026-11-12T15:00:00Z");

	private static final String NOT_RECEIVED = "urn:mangateca:problem:review-product-not-received";

	private static final String ALREADY_EXISTS = "urn:mangateca:problem:review-already-exists";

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

	@BeforeEach
	void setUp() {
		this.clock.set(NOW);
		this.client = new ReviewClient(this.restClient);
		this.orders = new OrderTestData(this.jdbc);
		this.catalog = new CatalogTestData(this.jdbc);
		clearAll();
		this.publisher = this.catalog.publisher("Editorial " + UUID.randomUUID());
		this.product = this.catalog.product("Berserk 1", this.publisher).status(PublicationStatus.PUBLISHED).insert();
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
	@DisplayName("US1-1: con el producto recibido, POST devuelve 201 VISIBLE y la reseña existe")
	void shouldCreateReviewForReceivedProduct() {
		UUID customer = this.reviews.customer("Ana");
		order(customer, OrderStatus.DELIVERED, this.product);

		EntityExchangeResult<String> result = create(customer,
				Map.of("productId", this.product, "rating", 4, "comment", "Muy buena edición"));

		assertThat(result.getStatus().value()).isEqualTo(201);
		JsonNode body = json(result);
		assertThat(body.path("status").asString()).isEqualTo("VISIBLE");
		assertThat(body.path("rating").asInt()).isEqualTo(4);
		assertThat(body.path("comment").asString()).isEqualTo("Muy buena edición");
		assertThat(body.path("productId").asString()).isEqualTo(this.product.toString());
		assertThat(body.path("productTitle").asString()).isEqualTo("Berserk 1");
		assertThat(Instant.parse(body.path("createdAt").asString())).isEqualTo(NOW);
		assertThat(body.has("editedAt")).isFalse();
		assertThat(body.has("hiddenReason")).isFalse();
		Map<String, Object> row = this.reviews.row(UUID.fromString(body.path("id").asString()));
		assertThat(row.get("author_id")).isEqualTo(customer);
		assertThat(row.get("product_id")).isEqualTo(this.product);
		assertThat(row.get("status")).isEqualTo("VISIBLE");
	}

	@Test
	@DisplayName("US1-2: sin comentario se crea sin comentario; un comentario en blanco equivale a ausente y se recorta")
	void shouldCreateWithoutCommentAndNormalizeIt() {
		UUID customer = this.reviews.customer("Ana");
		order(customer, OrderStatus.DELIVERED, this.product);

		EntityExchangeResult<String> result = create(customer, Map.of("productId", this.product, "rating", 5));

		assertThat(result.getStatus().value()).isEqualTo(201);
		assertThat(json(result).has("comment")).isFalse();
		UUID id = UUID.fromString(json(result).path("id").asString());
		assertThat(this.reviews.row(id).get("comment")).isNull();

		delete(customer, id);
		EntityExchangeResult<String> blank = create(customer,
				Map.of("productId", this.product, "rating", 5, "comment", "   "));
		assertThat(blank.getStatus().value()).isEqualTo(201);
		assertThat(json(blank).has("comment")).isFalse();

		delete(customer, UUID.fromString(json(blank).path("id").asString()));
		EntityExchangeResult<String> padded = create(customer,
				Map.of("productId", this.product, "rating", 5, "comment", "  x  "));
		assertThat(json(padded).path("comment").asString()).isEqualTo("x");
	}

	@Test
	@DisplayName("US1-3: con la orden en PENDING_PAYMENT, PAID, SHIPPED o CANCELLED responde 409 not-received")
	void shouldRejectWhenProductWasNotDelivered() {
		for (OrderStatus status : List.of(OrderStatus.PENDING_PAYMENT, OrderStatus.PAID, OrderStatus.SHIPPED,
				OrderStatus.CANCELLED)) {
			UUID customer = this.reviews.customer("Cliente " + status);
			order(customer, status, this.product);

			EntityExchangeResult<String> result = create(customer, Map.of("productId", this.product, "rating", 3));

			assertProblem(result, 409, NOT_RECEIVED, "No has recibido este producto.");
		}
		assertThat(this.reviews.count()).isZero();
	}

	@Test
	@DisplayName("US1-4: con el producto recibido en dos órdenes y ya reseñado responde 409 already-exists")
	void shouldRejectSecondReviewOfTheSameProduct() {
		UUID customer = this.reviews.customer("Ana");
		order(customer, OrderStatus.DELIVERED, this.product);
		order(customer, OrderStatus.DELIVERED, this.product);
		assertThat(create(customer, Map.of("productId", this.product, "rating", 4)).getStatus().value())
			.isEqualTo(201);

		EntityExchangeResult<String> second = create(customer, Map.of("productId", this.product, "rating", 5));

		assertProblem(second, 409, ALREADY_EXISTS, "Ya reseñaste este producto.");
		assertThat(this.reviews.count()).isEqualTo(1);
	}

	@Test
	@DisplayName("US1-5: calificación fuera de 1..5 y comentario de más de 2000 caracteres tras recortar → 400")
	void shouldRejectInvalidInput() {
		UUID customer = this.reviews.customer("Ana");
		order(customer, OrderStatus.DELIVERED, this.product);

		for (int rating : new int[] { 0, 6 }) {
			EntityExchangeResult<String> result = create(customer, Map.of("productId", this.product, "rating", rating));
			assertThat(result.getStatus().value()).isEqualTo(400);
			assertThat(json(result).path("errors").findValuesAsString("field")).contains("rating");
		}
		EntityExchangeResult<String> tooLong = create(customer,
				Map.of("productId", this.product, "rating", 4, "comment", "  " + "a".repeat(2001) + "  "));
		assertThat(tooLong.getStatus().value()).isEqualTo(400);
		assertThat(json(tooLong).path("errors").findValuesAsString("field")).contains("comment");
		EntityExchangeResult<String> tooLongTitle = create(customer,
				Map.of("productId", this.product, "rating", 4, "title", "  " + "t".repeat(101) + "  "));
		assertThat(tooLongTitle.getStatus().value()).isEqualTo(400);
		assertThat(json(tooLongTitle).path("errors").findValuesAsString("field")).contains("title");
		assertThat(this.reviews.count()).isZero();
	}

	@Test
	@DisplayName("035 S2 (#4): crear y consultar reseña con title opcional recortado en respuesta propia, pública y admin")
	void shouldPersistAndExposeOptionalTitleAcrossEndpoints() {
		UUID customer = this.reviews.customer("Ana");
		UUID admin = this.reviews.admin("Admin");
		order(customer, OrderStatus.DELIVERED, this.product);

		EntityExchangeResult<String> created = create(customer,
				Map.of("productId", this.product, "rating", 5, "title", "  Obra maestra  ", "comment", "Excelente"));
		assertThat(created.getStatus().value()).isEqualTo(201);
		assertThat(json(created).path("title").asString()).isEqualTo("Obra maestra");

		EntityExchangeResult<String> publicList = this.client.productReviews(this.product, "", null);
		assertThat(json(publicList).path("content").path(0).path("title").asString()).isEqualTo("Obra maestra");

		EntityExchangeResult<String> adminList = this.client.adminList("", adminToken(admin));
		assertThat(json(adminList).path("content").path(0).path("title").asString()).isEqualTo("Obra maestra");
	}

	@Test
	@DisplayName("US1-6: producto UNPUBLISHED, DRAFT o inexistente → 409 product-unavailable")
	void shouldRejectUnavailableProduct() {
		UUID customer = this.reviews.customer("Ana");
		UUID unpublished = this.catalog.product("Despublicado", this.publisher)
			.status(PublicationStatus.UNPUBLISHED)
			.insert();
		UUID draft = this.catalog.product("Borrador", this.publisher).status(PublicationStatus.DRAFT).insert();
		order(customer, OrderStatus.DELIVERED, unpublished);

		for (UUID productId : List.of(unpublished, draft, UUID.randomUUID())) {
			EntityExchangeResult<String> result = create(customer, Map.of("productId", productId, "rating", 4));
			assertProblem(result, 409, UNAVAILABLE, "El producto no está disponible.");
		}
		assertThat(this.reviews.count()).isZero();
	}

	@Test
	@DisplayName("US1-7: sin token → 401; con token ADMIN (aunque tenga la orden entregada) → 403")
	void shouldRequireCustomerRole() {
		UUID admin = this.reviews.admin("Admin");
		order(admin, OrderStatus.DELIVERED, this.product);
		Map<String, Object> body = Map.of("productId", this.product, "rating", 4);

		assertThat(this.client.create(body, null).getStatus().value()).isEqualTo(401);
		assertThat(this.client.create(body, adminToken(admin)).getStatus().value()).isEqualTo(403);
		assertThat(this.reviews.count()).isZero();
	}

	@Test
	@DisplayName("Orden de comprobación (R9): producto no recibido y UNPUBLISHED → 409 product-unavailable, no not-received")
	void shouldCheckAvailabilityBeforeReception() {
		UUID customer = this.reviews.customer("Ana");
		UUID unpublished = this.catalog.product("Despublicado", this.publisher)
			.status(PublicationStatus.UNPUBLISHED)
			.insert();

		EntityExchangeResult<String> result = create(customer, Map.of("productId", unpublished, "rating", 4));

		assertProblem(result, 409, UNAVAILABLE, "El producto no está disponible.");
	}

	private EntityExchangeResult<String> create(UUID customer, Object body) {
		return this.client.create(body, customerToken(customer));
	}

	private void delete(UUID customer, UUID reviewId) {
		this.reviews.delete(reviewId);
	}

	private UUID order(UUID customer, OrderStatus status, UUID productId) {
		return this.orders.order(customer, this.reviews.email(customer), status, NOW.minusSeconds(86400 * 10),
				NOW.minusSeconds(86400 * 9), Map.of(productId, 1), Map.of(productId, 5000L),
				Map.of(productId, "Berserk 1"));
	}

	private String customerToken(UUID customer) {
		return this.tokens.token(customer.toString(), List.of("CUSTOMER"), this.reviews.email(customer));
	}

	private String adminToken(UUID admin) {
		return this.tokens.token(admin.toString(), List.of("ADMIN"), this.reviews.email(admin));
	}

	private static void assertProblem(EntityExchangeResult<String> result, int status, String type, String detail) {
		assertThat(result.getStatus().value()).isEqualTo(status);
		JsonNode body = json(result);
		assertThat(body.path("type").asString()).isEqualTo(type);
		assertThat(body.path("detail").asString()).isEqualTo(detail);
	}

}
