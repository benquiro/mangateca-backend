package com.mangateca.api.wishlist;

import static com.mangateca.api.ProblemDetailsAssertions.assertProblemDetails;
import static com.mangateca.api.wishlist.support.WishlistClient.json;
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
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.wishlist.support.WishlistClient;
import com.mangateca.api.wishlist.support.WishlistTestData;

import tools.jackson.databind.JsonNode;

/** 024 Constitución VI.3: 401/403 por ruta, 404 para el aviso ajeno y ninguna fuga entre clientes (FR-001, FR-018). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class WishlistSecurityIT {

	private static final Instant NOW = Instant.parse("2026-11-13T15:00:00Z");

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private WishlistTestData wishlist;

	private WishlistClient client;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private UUID product;

	private UUID ana;

	private UUID bruno;

	private UUID alertOfAna;

	@BeforeEach
	void setUp() {
		this.client = new WishlistClient(this.restClient);
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		clearAll();
		UUID publisher = this.catalog.publisher("Editorial " + UUID.randomUUID());
		this.product = this.catalog.product("Berserk 1", publisher).status(PublicationStatus.PUBLISHED).insert();
		this.inventory.stock(this.product, 0, 1);
		this.ana = this.wishlist.customer("ana@example.com");
		this.bruno = this.wishlist.customer("bruno@example.com");
		this.wishlist.item(this.ana, this.product, NOW);
		this.alertOfAna = this.wishlist.alert(this.ana, this.product, 1, NOW, false);
	}

	@AfterEach
	void tearDown() {
		clearAll();
	}

	private void clearAll() {
		this.wishlist.clear();
		this.catalog.clear();
	}

	private String customerToken(UUID id) {
		return this.tokens.token(id.toString(), List.of("CUSTOMER"), this.wishlist.email(id));
	}

	private String adminToken() {
		return this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "admin@example.com");
	}

	/** Las 8 rutas del contrato con una petición válida para cada una. */
	private List<Route> routes() {
		String items = WishlistClient.ITEMS_URI;
		String alerts = WishlistClient.ALERTS_URI;
		return List.of(new Route(HttpMethod.GET, items, null),
				new Route(HttpMethod.PUT, items + "/" + this.product, null),
				new Route(HttpMethod.DELETE, items + "/" + this.product, null),
				new Route(HttpMethod.GET, WishlistClient.PRODUCT_IDS_URI + "?productId=" + this.product, null),
				new Route(HttpMethod.GET, alerts, null), new Route(HttpMethod.GET, alerts + "/unread-count", null),
				new Route(HttpMethod.PUT, alerts + "/read-status", Map.of("read", true)),
				new Route(HttpMethod.PUT, alerts + "/" + this.alertOfAna + "/read-status", Map.of("read", true)));
	}

	@Test
	@DisplayName("US1-6 / FR-001: sin token cada una de las 8 rutas responde 401")
	void shouldRejectAnonymousCalls() {
		for (Route route : routes()) {
			EntityExchangeResult<String> result = this.client.exchange(route.method(), route.uri(), route.body(), null);

			assertThat(result.getStatus().value()).as("%s %s", route.method(), route.uri()).isEqualTo(401);
		}
	}

	@Test
	@DisplayName("US1-6 / FR-001: con token ADMIN cada una de las 8 rutas responde 403")
	void shouldRejectAdminCalls() {
		for (Route route : routes()) {
			EntityExchangeResult<String> result = this.client.exchange(route.method(), route.uri(), route.body(),
					adminToken());

			assertThat(result.getStatus().value()).as("%s %s", route.method(), route.uri()).isEqualTo(403);
		}
	}

	@Test
	@DisplayName("FR-018 / SC-006: un cliente solo ve lo suyo aunque otro tenga elementos y avisos del mismo producto")
	void shouldNotLeakBetweenCustomers() {
		String bruno = customerToken(this.bruno);

		assertThat(json(this.client.list("", bruno)).path("content")).isEmpty();
		assertThat(json(this.client.productIds("productId=" + this.product, bruno)).path("productIds")).isEmpty();
		assertThat(json(this.client.alerts("", bruno)).path("content")).isEmpty();
		assertThat(json(this.client.unreadCount(bruno)).path("unreadCount").asLong()).isZero();
		assertThat(json(this.client.list("", customerToken(this.ana))).path("content")).hasSize(1);
	}

	@Test
	@DisplayName("US4-5: marcar el aviso de otro cliente → 404 about:blank y el aviso no cambia")
	void shouldNotFoundWhenMarkingAForeignAlert() {
		EntityExchangeResult<String> result = this.client.markRead(this.alertOfAna, Map.of("read", true),
				customerToken(this.bruno));

		assertProblemDetails(result, 404, WishlistClient.ALERTS_URI + "/" + this.alertOfAna + "/read-status");
		assertThat(this.wishlist.countUnread(this.ana)).isEqualTo(1);
		assertThat(this.client.markAllRead(Map.of("read", true), customerToken(this.bruno)).getStatus().value())
			.isEqualTo(204);
		assertThat(this.wishlist.countUnread(this.ana)).isEqualTo(1);
	}

	@Test
	@DisplayName("FR-008 / FR-018: el catálogo público es idéntico con el producto en listas y sin él, y no revela cuántos lo desean")
	void shouldNotChangeThePublicCatalog() {
		String detailBefore = anonymousGet("/api/v1/products/" + this.product);
		String listBefore = anonymousGet("/api/v1/products");
		this.wishlist.item(this.bruno, this.product, NOW);
		this.wishlist.fill(this.bruno, 10);

		String detailAfter = anonymousGet("/api/v1/products/" + this.product);
		String listAfter = anonymousGet("/api/v1/products");

		assertThat(detailAfter).isEqualTo(detailBefore);
		assertThat(listAfter).isEqualTo(listBefore);
		assertThat(detailAfter + listAfter).doesNotContainIgnoringCase("wish");
	}

	@Test
	@DisplayName("Edge: una cuenta bloqueada recibe la misma respuesta 401 que da la administración de usuarios (010) y conserva sus filas")
	void shouldTreatBlockedAccountsLikeTheIdentityModule() {
		String token = customerToken(this.ana);
		this.wishlist.block(this.ana);

		EntityExchangeResult<String> reference = this.client.exchange(HttpMethod.GET, "/api/v1/users/me", null, token);
		EntityExchangeResult<String> items = this.client.list("", token);
		EntityExchangeResult<String> alerts = this.client.alerts("", token);

		assertThat(reference.getStatus().value()).isEqualTo(401);
		for (EntityExchangeResult<String> result : List.of(items, alerts)) {
			assertThat(result.getStatus().value()).isEqualTo(reference.getStatus().value());
			assertThat(result.getResponseHeaders().getFirst("WWW-Authenticate"))
				.isEqualTo(reference.getResponseHeaders().getFirst("WWW-Authenticate"));
			JsonNode body = json(result);
			JsonNode expected = json(reference);
			assertThat(body.path("type")).isEqualTo(expected.path("type"));
			assertThat(body.path("title")).isEqualTo(expected.path("title"));
			assertThat(body.path("detail")).isEqualTo(expected.path("detail"));
		}
		assertThat(this.wishlist.countItems(this.ana)).isEqualTo(1);
		assertThat(this.wishlist.alerts(this.ana)).hasSize(1);
	}

	private String anonymousGet(String uri) {
		EntityExchangeResult<String> result = this.client.exchange(HttpMethod.GET, uri, null, null);
		assertThat(result.getStatus().value()).isEqualTo(200);
		return result.getResponseBody();
	}

	private record Route(HttpMethod method, String uri, Object body) {
	}

}
