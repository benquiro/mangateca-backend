package com.mangateca.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Recorrido HTTP de las mejoras de {@code backend-pendiente.md} (feature 037) contra la semilla completa, con
 * seguridad JWT real y PostgreSQL.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = { "mangateca.seed.enabled=true" })
@AutoConfigureRestTestClient
@Import(TestcontainersConfiguration.class)
class BackendPendingFlowIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final String SEED_PASSWORD = "Mangateca2026!";

	private static final String ADMIN_EMAIL = "operaciones@mangateca.example";

	private static final String TOKYO_GHOUL_1 = "5eed0000-0005-4000-8000-000000000006";

	private static final String TOKYO_GHOUL_SERIES = "5eed0000-0004-4000-8000-000000000003";

	private static final String WALKING_DEAD_1 = "5eed0000-0005-4000-8000-000000000031";

	private static final String BERSERK_1 = "5eed0000-0005-4000-8000-000000000003";

	@Autowired
	private RestTestClient client;

	@Test
	@DisplayName("S13-S15, S20: las listas administrativas traen la portada del producto")
	void shouldExposeCoverUrlInAdminLists() {
		String admin = login(ADMIN_EMAIL);

		assertCovers(json(get("/api/v1/admin/stock-levels?size=5", admin)).path("content"));
		assertCovers(json(get("/api/v1/admin/reports/low-stock-products", admin)).path("products"));
		assertCovers(json(get("/api/v1/admin/reports/best-sellers", admin)).path("items"));
		assertCovers(json(get("/api/v1/admin/reviews?size=5", admin)).path("content"));

		JsonNode returns = json(get("/api/v1/admin/return-requests?size=5", admin)).path("content");
		assertThat(returns).isNotEmpty();
		for (JsonNode request : returns) {
			assertCovers(request.path("lines"));
		}

		JsonNode collections = json(get("/api/v1/admin/collections?size=20", admin)).path("content");
		for (JsonNode collection : collections) {
			JsonNode detail = json(get("/api/v1/admin/collections/" + collection.path("id").asString(), admin));
			assertCovers(detail.path("products"));
		}
	}

	@Test
	@DisplayName("S1, S5, S7: stock bajo, fechas y total de tomos en el catálogo público")
	void shouldExposeLowStockDatesAndSeriesVolumeCount() {
		JsonNode low = json(get("/api/v1/products/" + TOKYO_GHOUL_1, null));
		assertThat(low.path("available").asBoolean()).isTrue();
		assertThat(low.path("lowStock").asBoolean()).isTrue();
		assertThat(low.path("stockQuantity").asInt()).isBetween(1, 5);
		JsonNode series = low.path("series");
		assertThat(series.path("id").asString()).isEqualTo(TOKYO_GHOUL_SERIES);
		assertThat(series.path("name").asString()).isNotBlank();
		assertThat(series.path("volumeCount").asLong())
			.isEqualTo(json(get("/api/v1/series/" + TOKYO_GHOUL_SERIES, null)).path("volumeCount").asLong());

		JsonNode soldOut = json(get("/api/v1/products/" + WALKING_DEAD_1, null));
		assertThat(soldOut.path("available").asBoolean()).isFalse();
		assertThat(soldOut.path("lowStock").asBoolean()).isFalse();
		assertThat(soldOut.path("stockQuantity").isNull()).isTrue();

		JsonNode ample = json(get("/api/v1/products/" + BERSERK_1, null));
		assertThat(ample.path("available").asBoolean()).isTrue();
		assertThat(ample.path("lowStock").asBoolean()).isFalse();
		assertThat(ample.path("stockQuantity").isNull()).as("no revela el inventario exacto").isTrue();
		assertThat(ample.path("series").path("volumeCount").asLong()).isPositive();

		JsonNode list = json(get("/api/v1/products?size=50", null)).path("content");
		assertThat(list).anySatisfy(card -> {
			assertThat(card.path("id").asString()).isEqualTo(TOKYO_GHOUL_1);
			assertThat(card.path("lowStock").asBoolean()).isTrue();
			assertThat(card.path("stockQuantity").asInt()).isBetween(1, 5);
		});
		for (JsonNode card : list) {
			assertThat(card.path("publicationDate").asString()).isNotBlank();
			assertThat(card.path("addedAt").asString()).isNotBlank();
			assertThat(card.has("lowStock")).isTrue();
		}
	}

	@Test
	@DisplayName("S2, S10: plazo de pago en el listado de órdenes y autores y editorial en el carrito")
	void shouldExposePaymentDeadlineAndCartCredits() {
		JsonNode orders = json(get("/api/v1/orders?size=20", login("cliente@mangateca.example"))).path("content");
		assertThat(orders).isNotEmpty();
		for (JsonNode order : orders) {
			assertThat(order.path("paymentDeadline").asString()).isNotBlank();
		}

		JsonNode cart = json(get("/api/v1/carts/me", login("lectora@example.com")));
		assertThat(cart.path("items")).isNotEmpty();
		for (JsonNode item : cart.path("items")) {
			assertThat(item.path("authors")).isNotEmpty();
			assertThat(item.path("authors").get(0).path("name").asString()).isNotBlank();
			assertThat(item.path("publisher").path("name").asString()).isNotBlank();
		}
	}

	private static void assertCovers(JsonNode items) {
		assertThat(items).isNotEmpty();
		for (JsonNode item : items) {
			assertThat(item.path("coverUrl").asString()).startsWith("https://");
		}
	}

	private String login(String email) {
		EntityExchangeResult<String> res = postJson("/api/v1/auth/login", null,
				Map.of("email", email, "password", SEED_PASSWORD));
		assertThat(res.getStatus().value()).isEqualTo(200);
		return json(res).path("access_token").asString();
	}

	private EntityExchangeResult<String> get(String uri, String token) {
		RestTestClient.RequestHeadersSpec<?> spec = this.client.get().uri(uri);
		if (token != null) {
			spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
		}
		return spec.exchange().expectBody(String.class).returnResult();
	}

	private EntityExchangeResult<String> postJson(String uri, String token, Object body) {
		RestTestClient.RequestBodySpec spec = this.client.post().uri(uri).contentType(MediaType.APPLICATION_JSON);
		if (token != null) {
			spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
		}
		return spec.body(MAPPER.writeValueAsString(body)).exchange().expectBody(String.class).returnResult();
	}

	private static JsonNode json(EntityExchangeResult<String> result) {
		return MAPPER.readTree(result.getResponseBody());
	}

}
