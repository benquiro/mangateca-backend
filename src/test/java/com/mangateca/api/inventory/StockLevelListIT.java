package com.mangateca.api.inventory;

import static org.assertj.core.api.Assertions.assertThat;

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

/** US4: el listado paginado de stocks con los filtros de stock bajo y de estado. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "mangateca.inventory.low-stock-threshold=5")
@AutoConfigureRestTestClient
class StockLevelListIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final String URI = "/api/v1/admin/stock-levels";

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
	@DisplayName("US4 escenario 1: lowStock=true incluye el umbral (5) y excluye lo que lo supera")
	void shouldListOnlyLowStock() {
		UUID zero = product("Cero", PublicationStatus.PUBLISHED, 0);
		UUID five = product("Cinco", PublicationStatus.PUBLISHED, 5);
		UUID six = product("Seis", PublicationStatus.PUBLISHED, 6);

		JsonNode json = ok(list("?lowStock=true"));

		assertThat(ids(json)).containsExactlyInAnyOrder(zero, five).doesNotContain(six);
		assertThat(json.path("page").path("totalElements").asLong()).isEqualTo(2);
	}

	@Test
	@DisplayName("US4 escenario 2: orden por cantidad ascendente, empates por productId, con todos los campos y metadatos")
	void shouldOrderByQuantityThenProductId() {
		UUID eight = product("Ocho", PublicationStatus.PUBLISHED, 8);
		UUID zero = product("Cero", PublicationStatus.PUBLISHED, 0);
		UUID three = product("Tres", PublicationStatus.DRAFT, 3);

		JsonNode json = ok(list(""));

		assertThat(ids(json)).containsExactly(zero, three, eight);
		JsonNode first = json.path("content").get(0);
		assertThat(first.path("productId").asString()).isEqualTo(zero.toString());
		assertThat(first.path("title").asString()).isEqualTo("Cero");
		assertThat(first.path("status").asString()).isEqualTo("PUBLISHED");
		assertThat(first.path("quantity").asInt()).isZero();
		assertThat(first.path("lowStock").asBoolean()).isTrue();
		assertThat(first.path("version").asLong()).isEqualTo(1);
		assertThat(first.path("lastMovementAt").isNull()).isFalse();
		UUID unmoved = this.catalog.product("SinMovimiento", this.publisher).status(PublicationStatus.DRAFT).insert();
		this.inventory.stock(unmoved, 0, 0);
		JsonNode withUnmoved = ok(list("?status=DRAFT"));
		for (JsonNode item : withUnmoved.path("content")) {
			if (unmoved.toString().equals(item.path("productId").asString())) {
				assertThat(item.path("lastMovementAt").isNull()).isTrue();
			}
		}
		JsonNode last = json.path("content").get(2);
		assertThat(last.path("lowStock").asBoolean()).isFalse();
		assertThat(json.path("content").get(1).path("status").asString()).isEqualTo("DRAFT");
		assertThat(json.path("page").path("size").asInt()).isEqualTo(20);
		assertThat(json.path("page").path("number").asInt()).isZero();
		assertThat(json.path("page").path("totalElements").asLong()).isEqualTo(3);
		assertThat(json.path("page").path("totalPages").asInt()).isEqualTo(1);
	}

	@Test
	@DisplayName("Edge Cases: con la misma cantidad se ordena por productId ascendente")
	void shouldBreakTiesByProductId() {
		UUID a = product("A", PublicationStatus.PUBLISHED, 2);
		UUID b = product("B", PublicationStatus.PUBLISHED, 2);

		JsonNode json = ok(list(""));

		// PostgreSQL ordena uuid byte a byte sin signo (= orden de la cadena hex), no como UUID.compareTo.
		List<UUID> expected = List.of(a, b).stream().sorted(Comparator.comparing(UUID::toString)).toList();
		assertThat(ids(json)).containsExactlyElementsOf(expected);
	}

	@Test
	@DisplayName("US4 escenario 3: el filtro status solo devuelve productos de ese estado")
	void shouldFilterByStatus() {
		product("Borrador", PublicationStatus.DRAFT, 1);
		UUID published = product("Publicado", PublicationStatus.PUBLISHED, 1);
		product("Despublicado", PublicationStatus.UNPUBLISHED, 1);

		JsonNode json = ok(list("?status=PUBLISHED"));

		assertThat(ids(json)).containsExactly(published);
		assertThat(json.path("page").path("totalElements").asLong()).isEqualTo(1);
	}

	@Test
	@DisplayName("US4 escenario 4: lowStock y status se combinan; lowStock=false no filtra; estado sin productos => página vacía")
	void shouldCombineFilters() {
		UUID draft = product("Borrador", PublicationStatus.DRAFT, 2);
		UUID published = product("Publicado", PublicationStatus.PUBLISHED, 2);

		assertThat(ids(ok(list("?lowStock=true&status=DRAFT")))).containsExactly(draft);
		assertThat(ids(ok(list("?lowStock=false")))).containsExactlyInAnyOrder(draft, published);

		JsonNode empty = ok(list("?status=UNPUBLISHED"));
		assertThat(empty.path("content")).isEmpty();
		assertThat(empty.path("page").path("totalElements").asLong()).isZero();
		assertThat(empty.path("page").path("totalPages").asInt()).isZero();
	}

	@Test
	@DisplayName("Edge Cases: una página fuera de rango responde 200 con contenido vacío")
	void shouldReturnEmptyContentForOutOfRangePage() {
		product("Uno", PublicationStatus.PUBLISHED, 1);

		JsonNode json = ok(list("?page=50"));

		assertThat(json.path("content")).isEmpty();
		assertThat(json.path("page").path("totalElements").asLong()).isEqualTo(1);
	}

	private UUID product(String title, PublicationStatus status, int quantity) {
		UUID id = this.catalog.product(title, this.publisher).status(status).insert();
		this.inventory.stock(id, quantity, 1);
		return id;
	}

	private EntityExchangeResult<String> list(String query) {
		return this.client.get()
			.uri(URI + query)
			.header(HttpHeaders.AUTHORIZATION,
					"Bearer " + this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "admin@example.com"))
			.exchange()
			.returnResult(String.class);
	}

	private static JsonNode ok(EntityExchangeResult<String> result) {
		assertThat(result.getStatus().value()).isEqualTo(200);
		return MAPPER.readTree(result.getResponseBody());
	}

	private static List<UUID> ids(JsonNode page) {
		List<UUID> ids = new ArrayList<>();
		for (JsonNode item : page.path("content")) {
			ids.add(UUID.fromString(item.path("productId").asString()));
		}
		return ids;
	}

}
