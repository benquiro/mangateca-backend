package com.mangateca.api.review;

import static com.mangateca.api.review.support.ReviewClient.json;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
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

/** 023 Constitución VI.3: 401/403 por ruta, 404 para la reseña ajena y anónimo solo en la lectura pública. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class ReviewSecurityIT {

	private static final Instant NOW = Instant.parse("2026-11-12T15:00:00Z");

	private static final String GARBAGE_TOKEN = "no-es-un-jwt";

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

	private UUID product;

	private UUID ana;

	private UUID ben;

	private UUID reviewId;

	@BeforeEach
	void setUp() {
		this.clock.set(NOW);
		this.client = new ReviewClient(this.restClient);
		this.orders = new OrderTestData(this.jdbc);
		this.catalog = new CatalogTestData(this.jdbc);
		clearAll();
		UUID publisher = this.catalog.publisher("Editorial " + UUID.randomUUID());
		this.product = this.catalog.product("Berserk 1", publisher).status(PublicationStatus.PUBLISHED).insert();
		this.ana = this.reviews.customer("Ana");
		this.ben = this.reviews.customer("Ben");
		this.reviewId = this.reviews.review(this.product, this.ana, 4, "Buena", Instant.parse("2026-11-01T12:00:00Z"));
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

	record Route(HttpMethod method, String uri, Object body) {

		@Override
		public String toString() {
			return this.method + " " + this.uri.replaceAll("[0-9a-f]{8}-[0-9a-f-]{27}", "{id}");
		}

	}

	@Test
	@DisplayName("GET /products/{id}/reviews es público: 200 sin token, con CUSTOMER, con ADMIN y con un token inválido")
	void publicReadIsOpenToEveryone() {
		String uri = "/api/v1/products/" + this.product + "/reviews";
		for (String token : new String[] { null, customerToken(this.ana), adminToken(), GARBAGE_TOKEN }) {
			assertThat(this.client.exchange(HttpMethod.GET, uri, null, token).getStatus().value())
				.as("token %s", token == null ? "ausente" : token.substring(0, Math.min(8, token.length())))
				.isEqualTo(200);
		}
	}

	@Test
	@DisplayName("POST, PUT y DELETE sobre /products/{id}/reviews sin token → 401: la cadena anónima solo abre lectura")
	void anonymousChainOnlyOpensReads() {
		String uri = "/api/v1/products/" + this.product + "/reviews";
		for (HttpMethod method : List.of(HttpMethod.POST, HttpMethod.PUT, HttpMethod.DELETE)) {
			assertThat(this.client.exchange(method, uri, Map.of("rating", 5), null).getStatus().value())
				.as(method.name())
				.isEqualTo(401);
		}
	}

	static Stream<Arguments> customerRoutes() {
		UUID id = UUID.randomUUID();
		return Stream.of(Arguments.of(new Route(HttpMethod.GET, "/api/v1/users/me/reviews", null)),
				Arguments.of(new Route(HttpMethod.POST, "/api/v1/users/me/reviews",
						Map.of("productId", id, "rating", 5))),
				Arguments.of(new Route(HttpMethod.PUT, "/api/v1/users/me/reviews/" + id, Map.of("rating", 5))),
				Arguments.of(new Route(HttpMethod.DELETE, "/api/v1/users/me/reviews/" + id, null)),
				Arguments.of(new Route(HttpMethod.GET, "/api/v1/users/me/reviewable-products", null)));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("customerRoutes")
	@DisplayName("Rutas del cliente: 401 sin token y con token inválido, 403 con ADMIN, respuesta de negocio con CUSTOMER")
	void customerRoutesRequireTheCustomerRole(Route route) {
		assertThat(status(route, null)).isEqualTo(401);
		assertThat(status(route, GARBAGE_TOKEN)).isEqualTo(401);
		assertThat(status(route, adminToken())).isEqualTo(403);
		assertThat(status(route, customerToken(this.ben))).isNotIn(401, 403);
	}

	static Stream<Arguments> adminRoutes() {
		return Stream.of(Arguments.of(new Route(HttpMethod.GET, "/api/v1/admin/reviews", null)),
				Arguments.of(new Route(HttpMethod.PUT, "/api/v1/admin/reviews/{id}/status",
						Map.of("status", "HIDDEN", "reason", "Motivo"))));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("adminRoutes")
	@DisplayName("Rutas de administración: 401 sin token y con token inválido, 403 con CUSTOMER, 200 con ADMIN")
	void adminRoutesRequireTheAdminRole(Route route) {
		Route concrete = new Route(route.method(), route.uri().replace("{id}", this.reviewId.toString()),
				route.body());

		assertThat(status(concrete, null)).isEqualTo(401);
		assertThat(status(concrete, GARBAGE_TOKEN)).isEqualTo(401);
		assertThat(status(concrete, customerToken(this.ana))).isEqualTo(403);
		assertThat(status(concrete, adminToken())).isEqualTo(200);
	}

	@Test
	@DisplayName("FR-007 (IDOR): editar o borrar la reseña de otro cliente → 404 y la fila queda intacta")
	void otherCustomersReviewBehavesAsMissing() {
		Map<String, Object> before = this.reviews.row(this.reviewId);

		EntityExchangeResult<String> edit = this.client.update(this.reviewId, Map.of("rating", 1),
				customerToken(this.ben));
		EntityExchangeResult<String> delete = this.client.delete(this.reviewId, customerToken(this.ben));

		assertThat(edit.getStatus().value()).isEqualTo(404);
		assertThat(delete.getStatus().value()).isEqualTo(404);
		assertThat(this.reviews.row(this.reviewId)).isEqualTo(before);
	}

	@Test
	@DisplayName("FR-001: un authorId en el cuerpo del POST se ignora; la reseña queda a nombre del sub del token")
	void authorComesFromTheToken() {
		this.orders.order(this.ben, this.reviews.email(this.ben),
				com.mangateca.api.order.domain.OrderStatus.DELIVERED, NOW.minusSeconds(864000),
				NOW.minusSeconds(800000), Map.of(this.product, 1), Map.of(this.product, 5000L),
				Map.of(this.product, "Berserk 1"));

		EntityExchangeResult<String> result = this.client.create(
				Map.of("productId", this.product, "rating", 5, "authorId", this.ana), customerToken(this.ben));

		assertThat(result.getStatus().value()).isEqualTo(201);
		UUID id = UUID.fromString(json(result).path("id").asString());
		assertThat(this.reviews.row(id).get("author_id")).isEqualTo(this.ben);
	}

	@Test
	@DisplayName("SC-006: la lista pública no contiene el correo ni el ID de ningún autor")
	void publicListNeverLeaksAuthorIdentity() {
		this.reviews.review(this.product, this.ben, 3, "Regular", Instant.parse("2026-11-02T12:00:00Z"));

		String body = this.client.productReviews(this.product, "", null).getResponseBody();

		for (UUID author : List.of(this.ana, this.ben)) {
			assertThat(body).doesNotContain(author.toString()).doesNotContain(this.reviews.email(author));
		}
	}

	private int status(Route route, String token) {
		return this.client.exchange(route.method(), route.uri(), route.body(), token).getStatus().value();
	}

	private String customerToken(UUID customer) {
		return this.tokens.token(customer.toString(), List.of("CUSTOMER"), this.reviews.email(customer));
	}

	private String adminToken() {
		return this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "admin@example.com");
	}

}
