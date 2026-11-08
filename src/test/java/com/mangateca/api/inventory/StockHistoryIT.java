package com.mangateca.api.inventory;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** US3: el historial paginado de movimientos, del más reciente al más antiguo. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class StockHistoryIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final UUID ADMIN_ID = UUID.randomUUID();

	private static final String ADMIN_EMAIL = "admin@example.com";

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private UUID publisher;

	@BeforeEach
	void cleanCatalog() {
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		this.catalog.clear();
		this.publisher = this.catalog.publisher("Editorial");
	}

	@AfterEach
	void cleanUp() {
		this.catalog.clear();
	}

	@Test
	@DisplayName("US3 escenario 1: el historial se pagina del más reciente al más antiguo")
	void shouldPageHistoryNewestFirst() {
		UUID product = newProduct();
		adjust(product, 5, "RESTOCK", 0);
		adjust(product, 3, "RESTOCK", 1);
		adjust(product, -1, "LOSS", 2);

		JsonNode first = ok(history(product, "?size=2"));
		assertThat(deltas(first)).containsExactly(-1, 3);
		assertThat(first.path("page").path("size").asInt()).isEqualTo(2);
		assertThat(first.path("page").path("number").asInt()).isZero();
		assertThat(first.path("page").path("totalElements").asLong()).isEqualTo(3);
		assertThat(first.path("page").path("totalPages").asInt()).isEqualTo(2);

		JsonNode second = ok(history(product, "?page=1&size=2"));
		assertThat(deltas(second)).containsExactly(5);
		assertThat(second.path("page").path("number").asInt()).isEqualTo(1);
	}

	@Test
	@DisplayName("US3 escenario 2: cada movimiento expone delta, saldo, motivo, nota y administrador, sin stockVersion")
	void shouldExposeMovementFields() {
		UUID product = newProduct();
		adjust(product, 7, "RESTOCK", 0);
		adjust(product, -2, "LOSS", 1, "Caja dañada");

		JsonNode movement = ok(history(product, "")).path("content").get(0);

		assertThat(movement.path("delta").asInt()).isEqualTo(-2);
		assertThat(movement.path("quantityAfter").asInt()).isEqualTo(5);
		assertThat(movement.path("reason").asString()).isEqualTo("LOSS");
		assertThat(movement.path("note").asString()).isEqualTo("Caja dañada");
		assertThat(movement.path("adminId").asString()).isEqualTo(ADMIN_ID.toString());
		assertThat(movement.path("adminEmail").asString()).isEqualTo(ADMIN_EMAIL);
		assertThat(movement.path("createdAt").isMissingNode() || movement.path("createdAt").isNull()).isFalse();
		assertThat(movement.has("stockVersion")).isFalse();
	}

	@Test
	@DisplayName("Edge Cases: un producto sin ajustes responde 200 con página vacía")
	void shouldReturnEmptyPageWithoutAdjustments() {
		UUID product = newProduct();

		JsonNode json = ok(history(product, ""));

		assertThat(json.path("content")).isEmpty();
		assertThat(json.path("page").path("totalElements").asLong()).isZero();
	}

	@Test
	@DisplayName("Edge Cases: una página fuera de rango responde 200 con contenido vacío")
	void shouldReturnEmptyContentForOutOfRangePage() {
		UUID product = newProduct();
		adjust(product, 1, "RESTOCK", 0);

		JsonNode json = ok(history(product, "?page=50"));

		assertThat(json.path("content")).isEmpty();
		assertThat(json.path("page").path("totalElements").asLong()).isEqualTo(1);
	}

	private UUID newProduct() {
		return this.catalog.product("Producto " + UUID.randomUUID(), this.publisher).insert();
	}

	private EntityExchangeResult<String> history(UUID product, String query) {
		return this.client.get()
			.uri("/api/v1/admin/products/" + product + "/stock-movements" + query)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken())
			.exchange()
			.returnResult(String.class);
	}

	private void adjust(UUID product, int delta, String reason, long version) {
		adjust(product, delta, reason, version, null);
	}

	private void adjust(UUID product, int delta, String reason, long version, String note) {
		String noteJson = note == null ? "" : ",\"note\":\"" + note + "\"";
		EntityExchangeResult<String> result = this.client.post()
			.uri("/api/v1/admin/products/" + product + "/stock-movements")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken())
			.contentType(MediaType.APPLICATION_JSON)
			.body("""
					{"delta":%d,"reason":"%s","version":%d%s}""".formatted(delta, reason, version, noteJson))
			.exchange()
			.returnResult(String.class);
		assertThat(result.getStatus().value()).isEqualTo(201);
	}

	private String adminToken() {
		return this.tokens.token(ADMIN_ID.toString(), List.of("ADMIN"), ADMIN_EMAIL);
	}

	private static JsonNode ok(EntityExchangeResult<String> result) {
		assertThat(result.getStatus().value()).isEqualTo(200);
		return MAPPER.readTree(result.getResponseBody());
	}

	private static List<Integer> deltas(JsonNode page) {
		List<Integer> deltas = new ArrayList<>();
		for (JsonNode movement : page.path("content")) {
			deltas.add(movement.path("delta").asInt());
		}
		return deltas;
	}

}
