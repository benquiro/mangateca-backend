package com.mangateca.api.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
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
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** US4 Escenarios 2, 3 y 4: efecto de publicar/despublicar en el catalogo publico (HTTP real + PostgreSQL). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class AdminPublicVisibilityIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final Instant FIRST_PUBLICATION = Instant.parse("2025-01-01T00:00:00Z");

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
	void cleanCatalogAfter() {
		this.data.clear();
	}

	@Test
	@DisplayName("US4 Escenario 2 / FR-016 / SC-003: un producto recien publicado aparece antes que uno publicado antes en el orden de novedades")
	void shouldListNewlyPublishedProductBeforeOlderPublishedOne() {
		UUID publisher = this.data.publisher("Editorial");
		UUID a = this.data.product("Producto A", publisher)
			.status(PublicationStatus.DRAFT)
			.createdAt(Instant.parse("2024-01-01T00:00:00Z"))
			.insert();
		this.data.product("Producto B", publisher).createdAt(Instant.parse("2025-06-01T00:00:00Z")).insert();

		assertThat(changeStatus(a, "PUBLISHED", 0).getStatus().value()).isEqualTo(200);

		JsonNode content = json(get("/api/v1/products")).path("content");
		List<String> titles = new ArrayList<>();
		for (JsonNode card : content) {
			titles.add(card.path("title").asString());
		}
		assertThat(titles).containsExactly("Producto A", "Producto B");
	}

	@Test
	@DisplayName("US4 Escenario 3 / FR-012 / FR-015: despublicar oculta el producto, su volumen y su autor, y el detalle es indistinguible de un UUID inexistente")
	void shouldHideUnpublishedProductEverywhereInPublicCatalog() {
		UUID publisher = this.data.publisher("Editorial");
		UUID author = this.data.author("Autor Exclusivo");
		UUID sharedAuthor = this.data.author("Autor Compartido");
		UUID series = this.data.series("Serie Unica", "Descripcion");
		UUID id = this.data.product("Titulo Despublicable", publisher)
			.series(series, 1)
			.authors(author, sharedAuthor)
			.insert();
		this.data.product("Titulo Permanente", publisher).series(series, 2).authors(sharedAuthor).insert();
		assertThat(get("/api/v1/products/" + id).getStatus().value()).isEqualTo(200);

		EntityExchangeResult<String> result = changeStatus(id, "UNPUBLISHED", 0);

		assertThat(result.getStatus().value()).isEqualTo(200);
		EntityExchangeResult<String> detail = get("/api/v1/products/" + id);
		EntityExchangeResult<String> unknown = get("/api/v1/products/" + UUID.randomUUID());
		assertThat(detail.getStatus().value()).isEqualTo(404);
		assertThat(unknown.getStatus().value()).isEqualTo(404);
		assertThat(withoutInstance(detail)).isEqualTo(withoutInstance(unknown));
		assertThat(get("/api/v1/products").getResponseBody()).doesNotContain("Titulo Despublicable");
		assertThat(get("/api/v1/products?q=Titulo Despublicable").getResponseBody())
			.doesNotContain("Titulo Despublicable");
		EntityExchangeResult<String> volumes = get("/api/v1/series/" + series + "/volumes");
		assertThat(volumes.getStatus().value()).isEqualTo(200);
		assertThat(volumes.getResponseBody()).doesNotContain("Titulo Despublicable")
			.contains("Titulo Permanente");
		EntityExchangeResult<String> authors = get("/api/v1/authors");
		assertThat(authors.getResponseBody()).doesNotContain("Autor Exclusivo").contains("Autor Compartido");
	}

	@Test
	@DisplayName("US4 Escenario 4 / FR-015: republicar un UNPUBLISHED conserva firstPublishedAt F en la respuesta y en la BD")
	void shouldKeepFirstPublishedAtWhenRepublishing() {
		UUID publisher = this.data.publisher("Editorial");
		UUID id = this.data.product("Producto Republicado", publisher)
			.status(PublicationStatus.UNPUBLISHED)
			.createdAt(FIRST_PUBLICATION)
			.insert();

		EntityExchangeResult<String> result = changeStatus(id, "PUBLISHED", 0);

		assertThat(result.getStatus().value()).isEqualTo(200);
		assertThat(Instant.parse(json(result).path("firstPublishedAt").asString())).isEqualTo(FIRST_PUBLICATION);
		Instant stored = this.jdbc.sql("SELECT first_published_at FROM products WHERE id = :id")
			.param("id", id)
			.query(Timestamp.class)
			.single()
			.toInstant();
		assertThat(stored).isEqualTo(FIRST_PUBLICATION);
		assertThat(get("/api/v1/products/" + id).getStatus().value()).isEqualTo(200);
		assertThat(get("/api/v1/products").getResponseBody()).contains("Producto Republicado");
	}

	@Test
	@DisplayName("US7 Escenario 3 / FR-023 / SC-006: el catalogo publico no expone claves administrativas de un producto creado y publicado por la API admin")
	void shouldNotExposeAdminKeysInPublicCatalog() {
		UUID publisher = this.data.publisher("Editorial");
		UUID author = this.data.author("Autor");
		UUID genre = this.data.genre("Genero");
		UUID series = this.data.series("Serie", "Descripcion");
		String body = """
				{"title":"Producto Admin","type":"MANGA","synopsis":"Sinopsis","authorIds":["%s"],"publisherId":"%s",\
				"genreIds":["%s"],"language":"es","pageCount":192,"publicationDate":"2024-01-15","price":9990,\
				"coverUrl":"https://covers.example/cover.jpg","seriesId":"%s","volumeNumber":1}
				""".formatted(author, publisher, genre, series);
		EntityExchangeResult<String> created = this.client.post()
			.uri("/api/v1/admin/products")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + this.tokens.token("00000000-0000-0000-0000-0000000000a1", List.of("ADMIN"), "admin@example.com"))
			.contentType(MediaType.APPLICATION_JSON)
			.body(body)
			.exchange()
			.returnResult(String.class);
		assertThat(created.getStatus().value()).isEqualTo(201);
		UUID id = UUID.fromString(json(created).path("id").asString());
		assertThat(changeStatus(id, "PUBLISHED", json(created).path("version").asLong()).getStatus().value())
			.isEqualTo(200);

		for (String uri : List.of("/api/v1/products", "/api/v1/products/" + id,
				"/api/v1/series/" + series + "/volumes")) {
			EntityExchangeResult<String> response = get(uri);
			assertThat(response.getStatus().value()).as(uri).isEqualTo(200);
			assertThat(response.getResponseBody()).as(uri).contains("Producto Admin");
			assertNoAdminKeys(json(response), uri);
		}
	}

	private static void assertNoAdminKeys(JsonNode node, String uri) {
		if (node.isObject()) {
			for (String key : List.of("status", "version", "createdAt", "updatedAt", "firstPublishedAt")) {
				assertThat(node.has(key)).as(uri + " no debe contener la clave " + key).isFalse();
			}
		}
		for (JsonNode child : node) {
			assertNoAdminKeys(child, uri);
		}
	}

	private static String withoutInstance(EntityExchangeResult<String> result) {
		ObjectNode node = (ObjectNode) MAPPER.readTree(result.getResponseBody());
		node.remove("instance");
		node.remove("requestId"); // unico por peticion (feature 016)
		return node.toString();
	}

	private EntityExchangeResult<String> changeStatus(UUID id, String status, long version) {
		return this.client.method(HttpMethod.PUT)
			.uri("/api/v1/admin/products/" + id + "/status")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + this.tokens.token("00000000-0000-0000-0000-0000000000a1", List.of("ADMIN"), "admin@example.com"))
			.contentType(MediaType.APPLICATION_JSON)
			.body("{\"status\":\"" + status + "\",\"version\":" + version + "}")
			.exchange()
			.returnResult(String.class);
	}

	private EntityExchangeResult<String> get(String uri) {
		return this.client.get().uri(uri).exchange().returnResult(String.class);
	}

	private static JsonNode json(EntityExchangeResult<String> result) {
		return MAPPER.readTree(result.getResponseBody());
	}

}
