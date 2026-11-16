package com.mangateca.api.catalog;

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
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** US3 / FR-009, FR-010, FR-029: fichas públicas de autor y editorial y su edición administrativa. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class ClassificationProfileIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final String IMAGE = "https://img.example/perfil.jpg";

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	private CatalogTestData data;

	private UUID publisher;

	private UUID author;

	@BeforeEach
	void setUp() {
		this.data = new CatalogTestData(this.jdbc);
		this.data.clear();
		this.publisher = this.data.publisher("Editorial Perfil");
		this.author = this.data.author("Autor Perfil");
		this.data.product("Publicado uno", this.publisher).authors(this.author).insert();
		this.data.product("Publicado dos", this.publisher).authors(this.author).insert();
		this.data.product("Borrador", this.publisher).authors(this.author).status(PublicationStatus.DRAFT).insert();
	}

	@AfterEach
	void tearDown() {
		this.data.clear();
	}

	@Test
	@DisplayName("US3 escenario 1: ficha con nombre, biografía, imagen y solo títulos publicados")
	void shouldReturnAuthorProfileCountingOnlyPublished() {
		put("/api/v1/admin/authors/" + this.author + "/profile",
				"{\"biography\":\"Biografía del autor\",\"imageUrl\":\"" + IMAGE + "\"}");

		JsonNode body = get("/api/v1/authors/" + this.author, 200);

		assertThat(body.path("id").asString()).isEqualTo(this.author.toString());
		assertThat(body.path("name").asString()).isEqualTo("Autor Perfil");
		assertThat(body.path("biography").asString()).isEqualTo("Biografía del autor");
		assertThat(body.path("imageUrl").asString()).isEqualTo(IMAGE);
		assertThat(body.path("publishedTitleCount").asInt()).isEqualTo(2);
	}

	@Test
	@DisplayName("US3 escenario 1: la editorial devuelve descripción, imagen y títulos publicados")
	void shouldReturnPublisherProfileCountingOnlyPublished() {
		put("/api/v1/admin/publishers/" + this.publisher + "/profile",
				"{\"description\":\"Descripción de la editorial\",\"imageUrl\":\"" + IMAGE + "\"}");

		JsonNode body = get("/api/v1/publishers/" + this.publisher, 200);

		assertThat(body.path("name").asString()).isEqualTo("Editorial Perfil");
		assertThat(body.path("description").asString()).isEqualTo("Descripción de la editorial");
		assertThat(body.path("imageUrl").asString()).isEqualTo(IMAGE);
		assertThat(body.path("publishedTitleCount").asInt()).isEqualTo(2);
	}

	@Test
	@DisplayName("US3 escenario 2: sin biografía ni imagen devuelve el nombre y los campos nulos, sin error")
	void shouldReturnNullFieldsWhenProfileIsEmpty() {
		JsonNode author = get("/api/v1/authors/" + this.author, 200);
		JsonNode publisher = get("/api/v1/publishers/" + this.publisher, 200);

		assertThat(author.path("name").asString()).isEqualTo("Autor Perfil");
		assertThat(author.path("biography").isNull()).isTrue();
		assertThat(author.path("imageUrl").isNull()).isTrue();
		assertThat(publisher.path("description").isNull()).isTrue();
		assertThat(publisher.path("imageUrl").isNull()).isTrue();
	}

	@Test
	@DisplayName("US3 escenario 3: un identificador inexistente responde 404")
	void shouldReturn404ForUnknownId() {
		get("/api/v1/authors/" + UUID.randomUUID(), 404);
		get("/api/v1/publishers/" + UUID.randomUUID(), 404);
	}

	@Test
	@DisplayName("US3 escenario 4: una imagen que no es https o una biografía de más de 2.000 caracteres dan 400")
	void shouldRejectInvalidProfile() {
		String authorUri = "/api/v1/admin/authors/" + this.author + "/profile";
		String publisherUri = "/api/v1/admin/publishers/" + this.publisher + "/profile";
		String longText = "a".repeat(2001);

		assertThat(putStatus(authorUri, "{\"imageUrl\":\"http://img.example/a.jpg\"}")).isEqualTo(400);
		assertThat(putStatus(authorUri, "{\"biography\":\"" + longText + "\"}")).isEqualTo(400);
		assertThat(putStatus(publisherUri, "{\"imageUrl\":\"ftp://img.example/a.jpg\"}")).isEqualTo(400);
		assertThat(putStatus(publisherUri, "{\"description\":\"" + longText + "\"}")).isEqualTo(400);
		assertThat(putStatus(authorUri, "{\"biography\":\"" + "a".repeat(2000) + "\"}")).isEqualTo(200);
	}

	@Test
	@DisplayName("US3: el perfil de un identificador inexistente responde 404 al editarlo")
	void shouldReturn404WhenEditingUnknownProfile() {
		assertThat(putStatus("/api/v1/admin/authors/" + UUID.randomUUID() + "/profile", "{}")).isEqualTo(404);
		assertThat(putStatus("/api/v1/admin/publishers/" + UUID.randomUUID() + "/profile", "{}")).isEqualTo(404);
	}

	@Test
	@DisplayName("FR-029: el PUT 1.1.0 de renombrado no borra la biografía, la descripción ni la imagen")
	void shouldKeepProfileWhenRenamingWithExistingPut() {
		put("/api/v1/admin/authors/" + this.author + "/profile",
				"{\"biography\":\"Bio\",\"imageUrl\":\"" + IMAGE + "\"}");
		put("/api/v1/admin/publishers/" + this.publisher + "/profile",
				"{\"description\":\"Desc\",\"imageUrl\":\"" + IMAGE + "\"}");

		put("/api/v1/admin/authors/" + this.author, "{\"name\":\"Autor Renombrado\"}");
		put("/api/v1/admin/publishers/" + this.publisher, "{\"name\":\"Editorial Renombrada\"}");

		JsonNode author = get("/api/v1/authors/" + this.author, 200);
		JsonNode publisher = get("/api/v1/publishers/" + this.publisher, 200);
		assertThat(author.path("name").asString()).isEqualTo("Autor Renombrado");
		assertThat(author.path("biography").asString()).isEqualTo("Bio");
		assertThat(author.path("imageUrl").asString()).isEqualTo(IMAGE);
		assertThat(publisher.path("name").asString()).isEqualTo("Editorial Renombrada");
		assertThat(publisher.path("description").asString()).isEqualTo("Desc");
		assertThat(publisher.path("imageUrl").asString()).isEqualTo(IMAGE);
	}

	@Test
	@DisplayName("US3 / FR-010: la edición se refleja en la ficha ya leída (sube la generación de caché)")
	void shouldReflectEditAfterCachedRead() {
		get("/api/v1/authors/" + this.author, 200);

		put("/api/v1/admin/authors/" + this.author + "/profile", "{\"biography\":\"Nueva\"}");

		assertThat(get("/api/v1/authors/" + this.author, 200).path("biography").asString()).isEqualTo("Nueva");
	}

	private JsonNode get(String uri, int status) {
		EntityExchangeResult<String> result = this.client.get().uri(uri).exchange().returnResult(String.class);
		assertThat(result.getStatus().value()).as(uri).isEqualTo(status);
		return status == 200 ? MAPPER.readTree(result.getResponseBody()) : MAPPER.createObjectNode();
	}

	private void put(String uri, String body) {
		assertThat(putStatus(uri, body)).as(uri).isEqualTo(200);
	}

	private int putStatus(String uri, String body) {
		String admin = this.tokens.token("00000000-0000-0000-0000-0000000000a1", List.of("ADMIN"), "admin@example.com");
		return this.client.put()
			.uri(uri)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
			.contentType(MediaType.APPLICATION_JSON)
			.body(body)
			.exchange()
			.returnResult(String.class)
			.getStatus()
			.value();
	}

}
