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
