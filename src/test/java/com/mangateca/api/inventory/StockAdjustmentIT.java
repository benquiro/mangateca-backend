package com.mangateca.api.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** US2: el administrador ajusta el stock con motivo y versión, y los rechazos no cambian nada. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@TestPropertySource(properties = "mangateca.inventory.low-stock-threshold=5")
class StockAdjustmentIT {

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
	@DisplayName("US2 escenario 1: reponer 10 sobre 0 deja 10, versión 1 y un movimiento con el administrador")
	void shouldRestock() {
		UUID product = productWithStock(0, 0);

		EntityExchangeResult<String> result = adjust(product, 10, "RESTOCK", 0);

		assertThat(result.getStatus().value()).isEqualTo(201);
		JsonNode json = json(result);
		assertThat(json.path("stock").path("quantity").asInt()).isEqualTo(10);
		assertThat(json.path("stock").path("lowStock").asBoolean()).isFalse();
		assertThat(json.path("stock").path("version").asLong()).isEqualTo(1);
		assertThat(json.path("movement").path("reason").asString()).isEqualTo("RESTOCK");
		assertThat(json.path("movement").path("adminId").asString()).isEqualTo(ADMIN_ID.toString());
		assertThat(json.path("movement").path("adminEmail").asString()).isEqualTo(ADMIN_EMAIL);
		assertThat(this.inventory.countMovements(product)).isEqualTo(1);
	}

	@Test
	@DisplayName("US2 escenario 2: una pérdida mayor que el stock responde 409 insufficient-stock sin cambiar nada")
	void shouldRejectInsufficientStock() {
		UUID product = productWithStock(2, 0);

		EntityExchangeResult<String> result = adjust(product, -3, "LOSS", 0);

		assertThat(result.getStatus().value()).isEqualTo(409);
		JsonNode json = json(result);
		assertThat(json.path("type").asString()).isEqualTo("urn:mangateca:problem:insufficient-stock");
		assertThat(json.path("detail").asString()).doesNotContain("2").doesNotContain("-3");
		assertStock(product, 2);
		assertThat(this.inventory.countMovements(product)).isZero();
	}

	@ParameterizedTest(name = "{0} {1}")
	@CsvSource({ "RESTOCK, -3", "LOSS, 3" })
	@DisplayName("US2 escenario 3: un signo incompatible con el motivo responde 400 en delta sin cambiar nada")
	void shouldRejectIncompatibleSign(String reason, int delta) {
		UUID product = productWithStock(10, 0);

		EntityExchangeResult<String> result = adjust(product, delta, reason, 0);

		assertBadDelta(result);
		assertStock(product, 10);
	}

	@Test
	@DisplayName("US2 escenario 4: una corrección de 0 unidades responde 400 en delta")
	void shouldRejectZeroCorrection() {
		UUID product = productWithStock(10, 0);

		EntityExchangeResult<String> result = adjust(product, 0, "CORRECTION", 0);

		assertBadDelta(result);
		assertStock(product, 10);
	}

	@ParameterizedTest(name = "CORRECTION {0} sobre 10 → {1}")
	@CsvSource({ "4, 14", "-4, 6" })
	@DisplayName("US2 escenario 5: una corrección suma o resta unidades")
	void shouldApplyCorrection(int delta, int expected) {
		UUID product = productWithStock(10, 0);

		EntityExchangeResult<String> result = adjust(product, delta, "CORRECTION", 0);

		assertThat(result.getStatus().value()).isEqualTo(201);
		assertThat(json(result).path("stock").path("quantity").asInt()).isEqualTo(expected);
		assertStock(product, expected);
	}

	@Test
	@DisplayName("US2 escenario 7: con versión obsoleta y stock insuficiente gana la versión (409 stale-stock-version)")
	void shouldPreferStaleVersionOverInsufficientStock() {
		UUID product = productWithStock(2, 3);

		EntityExchangeResult<String> result = adjust(product, -3, "LOSS", 2);

		assertThat(result.getStatus().value()).isEqualTo(409);
		assertThat(json(result).path("type").asString()).isEqualTo("urn:mangateca:problem:stale-stock-version");
		assertStock(product, 2);
		assertThat(this.inventory.countMovements(product)).isZero();
	}

	@Test
	@DisplayName("US2 escenario 8: el stock de un borrador también se ajusta")
	void shouldAdjustDraft() {
		UUID product = this.catalog.product("Borrador", this.publisher).status(PublicationStatus.DRAFT).insert();
		this.inventory.stock(product, 0, 0);

		EntityExchangeResult<String> result = adjust(product, 5, "RESTOCK", 0);

		assertThat(result.getStatus().value()).isEqualTo(201);
		assertStock(product, 5);
	}

	@Test
	@DisplayName("R3: un producto sin fila de stock se ajusta con versión 0 y queda en versión 1")
	void shouldAdjustProductWithoutStockRow() {
		UUID product = this.catalog.product("Sin fila", this.publisher).insert();

		EntityExchangeResult<String> result = adjust(product, 1, "RESTOCK", 0);

		assertThat(result.getStatus().value()).isEqualTo(201);
		assertThat(json(result).path("stock").path("version").asLong()).isEqualTo(1);
		assertStock(product, 1);
	}

	@Test
	@DisplayName("Clarify 1: ajustar el stock no cambia la versión del producto")
	void shouldNotChangeProductVersion() {
		UUID product = productWithStock(0, 0);
		long before = productVersion(product);

		EntityExchangeResult<String> result = adjust(product, 3, "RESTOCK", 0);

		assertThat(result.getStatus().value()).isEqualTo(201);
		assertThat(productVersion(product)).isEqualTo(before);
	}

	private UUID productWithStock(int quantity, long version) {
		UUID product = this.catalog.product("Producto " + UUID.randomUUID(), this.publisher).insert();
		this.inventory.stock(product, quantity, version);
		return product;
	}

	private void assertStock(UUID product, int quantity) {
		Map<String, Object> row = this.inventory.findStock(product).orElseThrow();
		assertThat(((Number) row.get("quantity")).intValue()).isEqualTo(quantity);
	}

	private static void assertBadDelta(EntityExchangeResult<String> result) {
		assertThat(result.getStatus().value()).isEqualTo(400);
		List<String> fields = new ArrayList<>();
		for (JsonNode error : json(result).path("errors")) {
			fields.add(error.path("field").asString());
		}
		assertThat(fields).contains("delta");
	}

	private long productVersion(UUID product) {
		EntityExchangeResult<String> result = this.client.get()
			.uri("/api/v1/admin/products/" + product)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken())
			.exchange()
			.returnResult(String.class);
		assertThat(result.getStatus().value()).isEqualTo(200);
		return json(result).path("version").asLong();
	}

	private EntityExchangeResult<String> adjust(UUID product, int delta, String reason, long version) {
		return this.client.post()
			.uri("/api/v1/admin/products/" + product + "/stock-movements")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken())
			.contentType(MediaType.APPLICATION_JSON)
			.body("""
					{"delta":%d,"reason":"%s","version":%d}""".formatted(delta, reason, version))
			.exchange()
			.returnResult(String.class);
	}

	private String adminToken() {
		return this.tokens.token(ADMIN_ID.toString(), List.of("ADMIN"), ADMIN_EMAIL);
	}

	private static JsonNode json(EntityExchangeResult<String> result) {
		return MAPPER.readTree(result.getResponseBody());
	}

}
