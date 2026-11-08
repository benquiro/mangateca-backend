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
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** US5: la disponibilidad pública se consulta sin autenticarse y no revela cantidades. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class StockAvailabilityIT {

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
	@DisplayName("US5 escenario 1: solo los publicados aparecen, en el orden pedido; borradores e inexistentes se omiten")
	void shouldListOnlyPublishedProductsInRequestOrder() {
		UUID p1 = published(4);
		UUID p2 = published(0);
		UUID draft = product(PublicationStatus.DRAFT, 10);
		UUID missing = UUID.randomUUID();

		EntityExchangeResult<String> result = query(null, p1, p2, draft, missing);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode json = json(result);
		assertThat(json.size()).isEqualTo(2);
		assertThat(json.path(0).path("productId").asString()).isEqualTo(p1.toString());
		assertThat(json.path(0).path("available").asBoolean()).isTrue();
		assertThat(json.path(1).path("productId").asString()).isEqualTo(p2.toString());
		assertThat(json.path(1).path("available").asBoolean()).isFalse();
	}

	@Test
	@DisplayName("US5 escenario 2: cada elemento tiene exactamente productId y available")
	void shouldExposeOnlyProductIdAndAvailable() {
		UUID p1 = published(4);

		JsonNode json = json(query(null, p1));

		List<String> keys = new ArrayList<>();
		json.path(0).propertyNames().forEach(keys::add);
		assertThat(keys).containsExactlyInAnyOrder("productId", "available");
	}

	@Test
	@DisplayName("US5 escenario 4: los repetidos se quitan y el orden es el de la petición")
	void shouldDeduplicateAndKeepRequestOrder() {
		UUID p1 = published(4);
		UUID p2 = published(1);

		JsonNode duplicated = json(query(null, p1, p1));
		assertThat(duplicated.size()).isEqualTo(1);

		JsonNode ordered = json(query(null, p2, p1));
		assertThat(ordered.size()).isEqualTo(2);
		assertThat(ordered.path(0).path("productId").asString()).isEqualTo(p2.toString());
		assertThat(ordered.path(1).path("productId").asString()).isEqualTo(p1.toString());
	}

	@Test
	@DisplayName("US5 escenario 5: despublicar lo omite y republicar lo devuelve")
	void shouldFollowPublicationStatus() {
		UUID product = published(4);

		changeStatus(product, "UNPUBLISHED", 0);
		assertThat(json(query(null, product)).size()).isZero();

		changeStatus(product, "PUBLISHED", 1);
		JsonNode again = json(query(null, product));
		assertThat(again.size()).isEqualTo(1);
		assertThat(again.path(0).path("available").asBoolean()).isTrue();
	}

	@Test
	@DisplayName("US5 escenario 6: un ajuste se refleja en la siguiente consulta; sin fila de stock no está disponible")
	void shouldReflectAdjustmentsAndMissingStockRow() {
		UUID empty = published(0);
		UUID withoutRow = this.catalog.product("Sin fila", this.publisher).insert();

		EntityExchangeResult<String> adjusted = this.client.post()
			.uri("/api/v1/admin/products/" + empty + "/stock-movements")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken())
			.contentType(MediaType.APPLICATION_JSON)
			.body("""
					{"delta":3,"reason":"RESTOCK","version":0}""")
			.exchange()
			.returnResult(String.class);
		assertThat(adjusted.getStatus().value()).isEqualTo(201);

		JsonNode json = json(query(null, empty, withoutRow));
		assertThat(json.size()).isEqualTo(2);
		assertThat(json.path(0).path("available").asBoolean()).isTrue();
		assertThat(json.path(1).path("available").asBoolean()).isFalse();
	}

	@Test
	@DisplayName("Edge Cases: ningún publicado devuelve lista vacía y un administrador ve lo mismo que un invitado")
	void shouldReturnEmptyListAndSameResponseForAdmin() {
		UUID draft = product(PublicationStatus.DRAFT, 5);
		UUID p1 = published(2);

		assertThat(json(query(null, draft)).size()).isZero();

		String anonymous = query(null, p1).getResponseBody();
		String admin = query(adminToken(), p1).getResponseBody();
		assertThat(admin).isEqualTo(anonymous);
	}

	@Test
	@DisplayName("FR-019: un POST anónimo a la ruta responde 401")
	void shouldRejectAnonymousWrites() {
		EntityExchangeResult<String> result = this.client.post()
			.uri("/api/v1/stock-availabilities")
			.contentType(MediaType.APPLICATION_JSON)
			.body("{}")
			.exchange()
			.returnResult(String.class);

		assertThat(result.getStatus().value()).isEqualTo(401);
	}

	private UUID published(int quantity) {
		return product(PublicationStatus.PUBLISHED, quantity);
	}

	private UUID product(PublicationStatus status, int quantity) {
		UUID id = this.catalog.product("Producto " + UUID.randomUUID(), this.publisher).status(status).insert();
		this.inventory.stock(id, quantity, 0);
		return id;
	}

	private void changeStatus(UUID product, String status, long version) {
		EntityExchangeResult<String> result = this.client.put()
			.uri("/api/v1/admin/products/" + product + "/status")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken())
			.contentType(MediaType.APPLICATION_JSON)
			.body("""
					{"status":"%s","version":%d}""".formatted(status, version))
			.exchange()
			.returnResult(String.class);
		assertThat(result.getStatus().value()).isEqualTo(200);
	}

	private EntityExchangeResult<String> query(String token, UUID... ids) {
		List<String> parts = new ArrayList<>();
		for (UUID id : ids) {
			parts.add(id.toString());
		}
		RestTestClient.RequestHeadersSpec<?> request = this.client.get()
			.uri("/api/v1/stock-availabilities?productIds=" + String.join(",", parts));
		if (token != null) {
			request = request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
		}
		return request.exchange().returnResult(String.class);
	}

	private String adminToken() {
		return this.tokens.token(ADMIN_ID.toString(), List.of("ADMIN"), ADMIN_EMAIL);
	}

	private static JsonNode json(EntityExchangeResult<String> result) {
		return MAPPER.readTree(result.getResponseBody());
	}

}
