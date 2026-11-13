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

/** 024 US4: el cliente consulta sus avisos, cuenta los no leídos y los marca como leídos (FR-014 a FR-017). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class RestockAlertsIT {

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

	private UUID publisher;

	private UUID customer;

	private String token;

	@BeforeEach
	void setUp() {
		this.client = new WishlistClient(this.restClient);
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		clearAll();
		this.publisher = this.catalog.publisher("Editorial " + UUID.randomUUID());
		this.customer = this.wishlist.customer("ana@example.com");
		this.token = this.tokens.token(this.customer.toString(), List.of("CUSTOMER"),
				this.wishlist.email(this.customer));
	}

	@AfterEach
	void tearDown() {
		clearAll();
	}

	private void clearAll() {
		this.wishlist.clear();
		this.catalog.clear();
	}

	private UUID product(String title, PublicationStatus status, int quantity) {
		UUID id = this.catalog.product(title, this.publisher).status(status).insert();
		this.inventory.stock(id, quantity, 1);
		return id;
	}

	@Test
	@DisplayName("US4-1: los avisos llegan del más reciente al más antiguo (empate por id descendente) con sus campos")
	void shouldListNewestFirst() {
		UUID older = product("Antiguo", PublicationStatus.PUBLISHED, 3);
		UUID newer = product("Reciente", PublicationStatus.PUBLISHED, 0);
		UUID oldAlert = this.wishlist.alert(this.customer, older, 1, NOW.minusSeconds(60), true);
		UUID newAlert = this.wishlist.alert(this.customer, newer, 1, NOW, false);

		EntityExchangeResult<String> result = this.client.alerts("", this.token);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode content = json(result).path("content");
		assertThat(content).hasSize(2);
		JsonNode first = content.get(0);
		assertThat(first.path("id").asString()).isEqualTo(newAlert.toString());
		assertThat(first.path("productId").asString()).isEqualTo(newer.toString());
		assertThat(first.path("title").asString()).isEqualTo("Reciente");
		assertThat(first.path("coverUrl").asString()).isEqualTo("https://covers.example/cover.jpg");
		assertThat(first.path("available").asBoolean()).isFalse();
		assertThat(Instant.parse(first.path("createdAt").asString())).isEqualTo(NOW);
		assertThat(first.path("read").asBoolean()).isFalse();
		assertThat(content.get(1).path("id").asString()).isEqualTo(oldAlert.toString());
		assertThat(content.get(1).path("available").asBoolean()).isTrue();
		assertThat(content.get(1).path("read").asBoolean()).isTrue();
	}

	@Test
	@DisplayName("US4-1: con el mismo created_at el desempate es por id descendente (orden de bytes de PostgreSQL = orden del texto hexadecimal)")
	void shouldBreakTiesById() {
		UUID product = product("Producto", PublicationStatus.PUBLISHED, 1);
		UUID a = this.wishlist.alert(this.customer, product, 1, NOW, false);
		UUID b = this.wishlist.alert(this.customer, product, 2, NOW, false);

		JsonNode content = json(this.client.alerts("", this.token)).path("content");

		List<String> expected = List.of(a, b).stream().map(UUID::toString).sorted(java.util.Comparator.reverseOrder()).toList();
		assertThat(List.of(content.get(0).path("id").asString(), content.get(1).path("id").asString()))
			.containsExactlyElementsOf(expected);
	}

	@Test
	@DisplayName("US4-2 a US4-4: el recuento cuenta los no leídos; marcar uno lo baja y es idempotente; marcar todos lo deja en 0")
	void shouldCountAndMarkAsRead() {
		UUID product = product("Producto", PublicationStatus.PUBLISHED, 1);
		UUID first = this.wishlist.alert(this.customer, product, 1, NOW.minusSeconds(30), false);
		this.wishlist.alert(this.customer, product, 2, NOW.minusSeconds(20), false);
		this.wishlist.alert(this.customer, product, 3, NOW.minusSeconds(10), false);
		this.wishlist.alert(this.customer, product, 4, NOW, true);
		assertThat(json(this.client.unreadCount(this.token)).path("unreadCount").asLong()).isEqualTo(3);

		assertThat(this.client.markRead(first, Map.of("read", true), this.token).getStatus().value()).isEqualTo(204);
		assertThat(json(this.client.unreadCount(this.token)).path("unreadCount").asLong()).isEqualTo(2);
		assertThat(this.client.markRead(first, Map.of("read", true), this.token).getStatus().value()).isEqualTo(204);
		assertThat(json(this.client.unreadCount(this.token)).path("unreadCount").asLong()).isEqualTo(2);
		assertThat(this.client.markAllRead(Map.of("read", true), this.token).getStatus().value()).isEqualTo(204);

		assertThat(json(this.client.unreadCount(this.token)).path("unreadCount").asLong()).isZero();
		assertThat(this.client.markAllRead(Map.of("read", true), this.token).getStatus().value()).isEqualTo(204);
	}

	@Test
	@DisplayName("US4-3: read false o ausente → 400 con errors[read] y el aviso no cambia")
	void shouldRejectInvalidReadStatus() {
		UUID product = product("Producto", PublicationStatus.PUBLISHED, 1);
		UUID alert = this.wishlist.alert(this.customer, product, 1, NOW, false);

		for (Object body : List.of(Map.of("read", false), Map.of())) {
			EntityExchangeResult<String> one = this.client.markRead(alert, body, this.token);
			assertThat(one.getStatus().value()).isEqualTo(400);
			assertThat(json(one).path("errors").get(0).path("field").asString()).isEqualTo("read");
			EntityExchangeResult<String> all = this.client.markAllRead(body, this.token);
			assertThat(all.getStatus().value()).isEqualTo(400);
			assertThat(json(all).path("errors").get(0).path("field").asString()).isEqualTo("read");
		}
		assertThat(this.wishlist.countUnread(this.customer)).isEqualTo(1);
	}

	@Test
	@DisplayName("US4-5: el aviso de otro cliente y un UUID aleatorio → 404 about:blank; el aviso ajeno sigue sin leer")
	void shouldNotFoundForeignOrUnknownAlerts() {
		UUID product = product("Producto", PublicationStatus.PUBLISHED, 1);
		UUID other = this.wishlist.customer("bruno@example.com");
		UUID foreign = this.wishlist.alert(other, product, 1, NOW, false);

		EntityExchangeResult<String> foreignResult = this.client.markRead(foreign, Map.of("read", true), this.token);
		assertProblemDetails(foreignResult, 404,
				WishlistClient.ALERTS_URI + "/" + foreign + "/read-status");
		UUID unknown = UUID.randomUUID();
		EntityExchangeResult<String> unknownResult = this.client.markRead(unknown, Map.of("read", true), this.token);
		assertProblemDetails(unknownResult, 404, WishlistClient.ALERTS_URI + "/" + unknown + "/read-status");

		assertThat(this.wishlist.countUnread(other)).isEqualTo(1);
	}

	@Test
	@DisplayName("US4-6: un aviso de un producto ahora UNPUBLISHED sigue en la lista con available false")
	void shouldKeepAlertsOfUnpublishedProducts() {
		UUID product = product("Despublicado", PublicationStatus.UNPUBLISHED, 5);
		this.wishlist.alert(this.customer, product, 1, NOW, false);

		JsonNode alert = json(this.client.alerts("", this.token)).path("content").get(0);

		assertThat(alert.path("available").asBoolean()).isFalse();
		assertThat(alert.path("title").asString()).isEqualTo("Despublicado");
	}

	@Test
	@DisplayName("FR-017: tras marcar, la lista siguiente refleja read true; paginación y size=101 → 400")
	void shouldReflectReadStateAndPaginate() {
		UUID product = product("Producto", PublicationStatus.PUBLISHED, 1);
		UUID first = this.wishlist.alert(this.customer, product, 1, NOW.minusSeconds(10), false);
		this.wishlist.alert(this.customer, product, 2, NOW, false);
		this.client.markRead(first, Map.of("read", true), this.token);

		JsonNode page = json(this.client.alerts("size=1&page=1", this.token));

		assertThat(page.path("content")).hasSize(1);
		assertThat(page.path("content").get(0).path("id").asString()).isEqualTo(first.toString());
		assertThat(page.path("content").get(0).path("read").asBoolean()).isTrue();
		assertThat(page.path("page").path("totalPages").asInt()).isEqualTo(2);
		EntityExchangeResult<String> tooBig = this.client.alerts("size=101", this.token);
		assertThat(tooBig.getStatus().value()).isEqualTo(400);
		assertThat(json(tooBig).path("errors").get(0).path("field").asString()).isEqualTo("size");
	}

}
