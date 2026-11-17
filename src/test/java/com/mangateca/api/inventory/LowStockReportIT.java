package com.mangateca.api.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 021 US4: conteo de stock bajo y de agotados entre los productos publicados y los 10 más críticos (FR-013, FR-014,
 * FR-017; SC-005).
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "mangateca.inventory.low-stock-threshold=5")
@AutoConfigureRestTestClient
class LowStockReportIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final String URI = "/api/v1/admin/reports/low-stock-products";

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
	@DisplayName("US4-1: con stocks 0, 3, 5 y 6 y umbral 5 hay 3 con stock bajo y 1 agotado")
	void shouldCountLowAndOutOfStock() {
		UUID zero = product("Cero", PublicationStatus.PUBLISHED, 0);
		UUID three = product("Tres", PublicationStatus.PUBLISHED, 3);
		UUID five = product("Cinco", PublicationStatus.PUBLISHED, 5);
		product("Seis", PublicationStatus.PUBLISHED, 6);

		JsonNode report = report();

		assertThat(report.path("threshold").asInt()).isEqualTo(5);
		assertThat(report.path("lowStockCount").asLong()).isEqualTo(3);
		assertThat(report.path("outOfStockCount").asLong()).isEqualTo(1);
		assertThat(report.path("totalUnits").asLong()).isEqualTo(14);
		assertThat(ids(report)).containsExactly(zero, three, five);
	}

	@Test
	@DisplayName("US4-2: de 12 con stock bajo se listan los 10 más críticos, por cantidad y productId ascendentes")
	void shouldListTheTenMostCritical() {
		record Entry(UUID id, int quantity) {
		}
		List<Entry> entries = new ArrayList<>();
		for (int i = 0; i < 12; i++) {
			int quantity = i % 4;
			entries.add(new Entry(product("Producto " + i, PublicationStatus.PUBLISHED, quantity), quantity));
		}
		List<Entry> expected = entries.stream()
			.sorted(Comparator.comparingInt(Entry::quantity).thenComparing(entry -> entry.id().toString()))
			.limit(10)
			.toList();

		JsonNode report = report();

		assertThat(report.path("lowStockCount").asLong()).isEqualTo(12);
		assertThat(report.path("outOfStockCount").asLong()).isEqualTo(3);
		JsonNode products = report.path("products");
		assertThat(products).hasSize(10);
		for (int i = 0; i < 10; i++) {
			assertThat(products.get(i).path("productId").asString()).isEqualTo(expected.get(i).id().toString());
			assertThat(products.get(i).path("quantity").asInt()).isEqualTo(expected.get(i).quantity());
			assertThat(products.get(i).path("title").asString()).startsWith("Producto ");
		}
	}

	@Test
	@DisplayName("US4-3: un borrador y un producto despublicado agotados no se cuentan ni aparecen")
	void shouldIgnoreUnpublishedProducts() {
		UUID published = product("Publicado", PublicationStatus.PUBLISHED, 2);
		product("Borrador", PublicationStatus.DRAFT, 0);
		product("Despublicado", PublicationStatus.UNPUBLISHED, 0);

		JsonNode report = report();

		assertThat(report.path("lowStockCount").asLong()).isEqualTo(1);
		assertThat(report.path("outOfStockCount").asLong()).isZero();
		assertThat(ids(report)).containsExactly(published);
	}

	@Test
	@DisplayName("totalUnits suma solo el stock de los productos publicados (no borradores ni despublicados)")
	void shouldSumUnitsOfPublishedProductsOnly() {
		product("Publicado", PublicationStatus.PUBLISHED, 4);
		product("Borrador", PublicationStatus.DRAFT, 7);
		product("Despublicado", PublicationStatus.UNPUBLISHED, 9);

		JsonNode report = report();

		assertThat(report.path("totalUnits").asLong()).isEqualTo(4);
	}

	@Test
	@DisplayName("Sin productos publicados: 0, 0 y lista vacía")
	void shouldReturnZerosWithoutPublishedProducts() {
		product("Borrador", PublicationStatus.DRAFT, 0);

		JsonNode report = report();

		assertThat(report.path("threshold").asInt()).isEqualTo(5);
		assertThat(report.path("lowStockCount").asLong()).isZero();
		assertThat(report.path("outOfStockCount").asLong()).isZero();
		assertThat(report.path("products")).isEmpty();
	}

	@Test
	@DisplayName("SC-005: la consulta no modifica stocks ni movimientos")
	void shouldNotChangeAnyData() {
		UUID id = product("Tres", PublicationStatus.PUBLISHED, 3);
		this.inventory.movement(id, 3, 3, "CORRECTION", null, 1, Instant.parse("2026-11-01T12:00:00Z"));
		String before = this.inventory.snapshotHash();

		report();
		report();

		assertThat(this.inventory.snapshotHash()).isEqualTo(before);
	}

	// --- helpers ---

	private UUID product(String title, PublicationStatus status, int quantity) {
		UUID id = this.catalog.product(title, this.publisher).status(status).insert();
		this.inventory.stock(id, quantity, 1);
		return id;
	}

	private JsonNode report() {
		EntityExchangeResult<String> result = this.client.get()
			.uri(URI)
			.header(HttpHeaders.AUTHORIZATION,
					"Bearer " + this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "admin@example.com"))
			.exchange()
			.returnResult(String.class);
		assertThat(result.getStatus().value()).as(result.getResponseBody()).isEqualTo(200);
		return MAPPER.readTree(result.getResponseBody());
	}

	private static List<UUID> ids(JsonNode report) {
		List<UUID> ids = new ArrayList<>();
		report.path("products").forEach(item -> ids.add(UUID.fromString(item.path("productId").asString())));
		return ids;
	}

}
