package com.mangateca.api.inventory;

import static org.assertj.core.api.Assertions.assertThat;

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

/** US3 escenario 3 / FR-012: eliminar un borrador borra su stock y su historial. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class DraftDeletionCascadeIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final UUID ADMIN_ID = UUID.randomUUID();

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	@BeforeEach
	void cleanCatalog() {
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		this.catalog.clear();
	}

	@AfterEach
	void cleanUp() {
		this.catalog.clear();
	}

	@Test
	@DisplayName("US3 escenario 3: eliminar un borrador con stock e historial borra ambos")
	void shouldDeleteStockAndHistoryWithDraft() {
		UUID publisher = this.catalog.publisher("Editorial");
		UUID author = this.catalog.author("Autor");
		UUID genre = this.catalog.genre("Genero");
		String body = """
				{"title":"Borrador","type":"MANGA","synopsis":"Sinopsis","authorIds":["%s"],"publisherId":"%s",\
				"genreIds":["%s"],"language":"es","pageCount":192,"publicationDate":"2024-01-15","price":9990,\
				"coverUrl":"https://covers.example/cover.jpg"}
				""".formatted(author, publisher, genre);
		EntityExchangeResult<String> created = this.client.post()
			.uri("/api/v1/admin/products")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken())
			.contentType(MediaType.APPLICATION_JSON)
			.body(body)
			.exchange()
			.returnResult(String.class);
		assertThat(created.getStatus().value()).isEqualTo(201);
		JsonNode product = MAPPER.readTree(created.getResponseBody());
		UUID id = UUID.fromString(product.path("id").asString());
		long productVersion = product.path("version").asLong();

		assertThat(adjust(id, 3, 0).getStatus().value()).isEqualTo(201);
		assertThat(adjust(id, 2, 1).getStatus().value()).isEqualTo(201);
		assertThat(this.inventory.findStock(id)).isPresent();
		assertThat(this.inventory.countMovements(id)).isEqualTo(2);

		EntityExchangeResult<String> deleted = this.client.delete()
			.uri("/api/v1/admin/products/" + id + "?version=" + productVersion)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken())
			.exchange()
			.returnResult(String.class);

		assertThat(deleted.getStatus().value()).isEqualTo(204);
		assertThat(get("/api/v1/admin/products/" + id + "/stock").getStatus().value()).isEqualTo(404);
		assertThat(get("/api/v1/admin/products/" + id + "/stock-movements").getStatus().value()).isEqualTo(404);
		assertThat(this.inventory.findStock(id)).isEmpty();
		assertThat(this.inventory.countMovements(id)).isZero();
		EntityExchangeResult<String> levels = get("/api/v1/admin/stock-levels");
		assertThat(levels.getStatus().value()).isEqualTo(200);
		assertThat(levels.getResponseBody()).doesNotContain(id.toString());
	}

	@Test
	@DisplayName("R4: CatalogTestData.clear() vacía también stock_levels y stock_movements por la cascada")
	void shouldClearInventoryTablesWhenClearingCatalog() {
		UUID publisher = this.catalog.publisher("Editorial");
		UUID product = this.catalog.product("Producto", publisher).insert();
		this.inventory.stock(product, 4, 1);
		this.inventory.movement(product, 4, 4, "RESTOCK", null, 1, java.time.Instant.now());

		this.catalog.clear();

		assertThat(this.jdbc.sql("SELECT count(*) FROM stock_levels").query(Long.class).single()).isZero();
		assertThat(this.jdbc.sql("SELECT count(*) FROM stock_movements").query(Long.class).single()).isZero();
	}

	private EntityExchangeResult<String> adjust(UUID product, int delta, long version) {
		return this.client.post()
			.uri("/api/v1/admin/products/" + product + "/stock-movements")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken())
			.contentType(MediaType.APPLICATION_JSON)
			.body("""
					{"delta":%d,"reason":"RESTOCK","version":%d}""".formatted(delta, version))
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
		return this.tokens.token(ADMIN_ID.toString(), List.of("ADMIN"), "admin@example.com");
	}

}
