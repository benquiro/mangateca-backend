package com.mangateca.api.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** FR-003 / FR-020: el 404 del inventario es indistinguible del 404 de {@code catalog}. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class InventoryNotFoundIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@Test
	@DisplayName("US1 escenario 2: stock de un producto inexistente responde 404 igual que el catálogo")
	void shouldReturnCatalogNotFoundForUnknownProductStock() {
		UUID unknown = UUID.randomUUID();

		EntityExchangeResult<String> stock = get("/api/v1/admin/products/" + unknown + "/stock");
		EntityExchangeResult<String> catalog = get("/api/v1/admin/products/" + unknown);

		assertThat(stock.getStatus().value()).isEqualTo(404);
		assertThat(catalog.getStatus().value()).isEqualTo(404);
		assertThat(stock.getResponseHeaders().getContentType()).isNotNull()
			.matches(type -> type.isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
		assertThat(withoutInstance(stock)).isEqualTo(withoutInstance(catalog));
	}

	@Test
	@DisplayName("US2 escenario 9: ajustar un producto inexistente responde 404 igual que el catálogo")
	void shouldReturnCatalogNotFoundForUnknownProductAdjustment() {
		UUID unknown = UUID.randomUUID();

		EntityExchangeResult<String> adjustment = post(unknown, """
				{"delta":5,"reason":"RESTOCK","version":0}""");
		EntityExchangeResult<String> catalog = get("/api/v1/admin/products/" + unknown);

		assertThat(adjustment.getStatus().value()).isEqualTo(404);
		assertThat(adjustment.getResponseHeaders().getContentType()).isNotNull()
			.matches(type -> type.isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
		assertThat(withoutInstance(adjustment)).isEqualTo(withoutInstance(catalog));
	}

	@Test
	@DisplayName("US3 / FR-011: el historial de un producto inexistente responde 404 igual que el catálogo")
	void shouldReturnCatalogNotFoundForUnknownProductHistory() {
		UUID unknown = UUID.randomUUID();

		EntityExchangeResult<String> history = get("/api/v1/admin/products/" + unknown + "/stock-movements");
		EntityExchangeResult<String> catalog = get("/api/v1/admin/products/" + unknown);

		assertThat(history.getStatus().value()).isEqualTo(404);
		assertThat(history.getResponseHeaders().getContentType()).isNotNull()
			.matches(type -> type.isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
		assertThat(withoutInstance(history)).isEqualTo(withoutInstance(catalog));
	}

	@Test
	@DisplayName("Edge Cases: un cuerpo inválido sobre un producto inexistente responde 400 (se valida antes de buscar)")
	void shouldValidateBodyBeforeLookingUpProduct() {
		EntityExchangeResult<String> adjustment = post(UUID.randomUUID(), "{}");

		assertThat(adjustment.getStatus().value()).isEqualTo(400);
	}

	private EntityExchangeResult<String> post(UUID product, String body) {
		return this.client.post()
			.uri("/api/v1/admin/products/" + product + "/stock-movements")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken())
			.contentType(MediaType.APPLICATION_JSON)
			.body(body)
			.exchange()
			.returnResult(String.class);
	}

	private EntityExchangeResult<String> get(String uri) {
		return this.client.get()
			.uri(uri)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken())
			.exchange()
			.returnResult(String.class);
	}

	private String adminToken() {
		return this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "admin@example.com");
	}

	private static JsonNode withoutInstance(EntityExchangeResult<String> result) {
		ObjectNode body = (ObjectNode) MAPPER.readTree(result.getResponseBody());
		body.remove("instance");
		body.remove("requestId"); // unico por peticion (feature 016)
		return body;
	}

}
