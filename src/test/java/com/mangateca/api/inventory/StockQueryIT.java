package com.mangateca.api.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.support.CatalogTestData;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** US1 Escenario 1: el administrador consulta el stock de un producto recién creado. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@TestPropertySource(properties = "mangateca.inventory.low-stock-threshold=5")
class StockQueryIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	private CatalogTestData data;

	@BeforeEach
	void cleanCatalog() {
		this.data = new CatalogTestData(this.jdbc);
		this.data.clear();
	}

	@AfterEach
	void cleanUp() {
		this.data.clear();
	}

	@Test
	@DisplayName("US1 escenario 1: producto recién creado tiene stock 0, bajo, versión 0 y fecha de creación")
	void shouldReturnInitialStockForNewProduct() {
		UUID publisher = this.data.publisher("Editorial");
		UUID author = this.data.author("Autor");
		UUID genre = this.data.genre("Genero");
		String body = """
				{"title":"Dragon Ball 1","type":"MANGA","synopsis":"Sinopsis","authorIds":["%s"],"publisherId":"%s",\
				"genreIds":["%s"],"language":"es","pageCount":192,"publicationDate":"2024-01-15","price":9990,\
				"coverUrl":"https://covers.example/cover.jpg","version":0}
				""".formatted(author, publisher, genre);
		EntityExchangeResult<String> created = this.client.post()
			.uri("/api/v1/admin/products")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken())
			.contentType(MediaType.APPLICATION_JSON)
			.body(body)
			.exchange()
			.returnResult(String.class);
		assertThat(created.getStatus().value()).isEqualTo(201);
		String id = json(created).path("id").asString();

		// createdAt leído de la BD (GET admin), no el de la respuesta del POST
		Instant createdAt = Instant.parse(json(get("/api/v1/admin/products/" + id)).path("createdAt").asString());

		EntityExchangeResult<String> result = get("/api/v1/admin/products/" + id + "/stock");

		assertThat(result.getStatus().value()).isEqualTo(200);
		assertInitialStock(json(result), id, createdAt);
	}

	@Test
	@DisplayName("US1 escenario 1: producto sin fila de stock responde con cantidad 0 y su fecha de creación")
	void shouldReturnInitialStockForProductWithoutStockRow() {
		UUID publisher = this.data.publisher("Editorial");
		UUID product = this.data.product("Sin fila", publisher)
			.createdAt(Instant.now().minus(3, ChronoUnit.DAYS))
			.insert();
		Instant createdAt = this.jdbc.sql("SELECT created_at FROM products WHERE id = :id")
			.param("id", product)
			.query(Instant.class)
			.single();
		assertThat(this.jdbc.sql("SELECT count(*) FROM stock_levels WHERE product_id = :id")
			.param("id", product)
			.query(Long.class)
			.single()).isZero();

		EntityExchangeResult<String> result = get("/api/v1/admin/products/" + product + "/stock");

		assertThat(result.getStatus().value()).isEqualTo(200);
		assertInitialStock(json(result), product.toString(), createdAt);
	}

	private static void assertInitialStock(JsonNode stock, String id, Instant createdAt) {
		assertThat(stock.path("productId").asString()).isEqualTo(id);
		assertThat(stock.path("quantity").asInt()).isZero();
		assertThat(stock.path("lowStock").asBoolean()).isTrue();
		assertThat(stock.path("version").isNumber()).isTrue();
		assertThat(stock.path("version").asLong()).isZero();
		assertThat(Instant.parse(stock.path("updatedAt").asString())).isEqualTo(createdAt);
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

	private static JsonNode json(EntityExchangeResult<String> result) {
		return MAPPER.readTree(result.getResponseBody());
	}

}
