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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.support.CatalogTestData;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** FR-014 / R8: el filtro por estado viaja como un solo parámetro y no se rompe con 70 000 productos. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class StockLevelLargeStatusFilterIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	private CatalogTestData catalog;

	private UUID publisher;

	@BeforeEach
	void cleanCatalog() {
		this.catalog = new CatalogTestData(this.jdbc);
		this.catalog.clear();
		this.publisher = this.catalog.publisher("Editorial");
	}

	@AfterEach
	void cleanUp() {
		this.catalog.clear();
	}

	@Test
	@DisplayName("FR-014: filtrar por estado con 70 000 productos responde 200 con el total y una página de 100")
	void shouldFilterByStatusWith70000Products() {
		this.jdbc.sql("""
				INSERT INTO products (id, type, status, title, synopsis, price, isbn, language, page_count,
				  publication_date, cover_url, publisher_id, series_id, volume_number, created_at, version, updated_at,
				  first_published_at)
				SELECT gen_random_uuid(), 'MANGA', 'DRAFT', 'Bulk ' || g, 'Sinopsis', 1000, NULL, 'es', 100,
				  DATE '2024-01-01', 'https://example.com/c.jpg', :publisherId, NULL, NULL, now(), 0, now(), NULL
				FROM generate_series(1, 70000) AS g
				""").param("publisherId", this.publisher).update();
		this.jdbc.sql("""
				INSERT INTO stock_levels (product_id, quantity, version, updated_at)
				SELECT id, 0, 0, created_at FROM products WHERE title LIKE 'Bulk %'
				""").update();

		EntityExchangeResult<String> result = this.client.get()
			.uri("/api/v1/admin/stock-levels?status=DRAFT&size=100")
			.header(HttpHeaders.AUTHORIZATION,
					"Bearer " + this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "admin@example.com"))
			.exchange()
			.returnResult(String.class);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode json = MAPPER.readTree(result.getResponseBody());
		assertThat(json.path("page").path("totalElements").asLong()).isEqualTo(70_000);
		assertThat(json.path("content")).hasSize(100);
	}

}
