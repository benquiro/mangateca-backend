package com.mangateca.api.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.catalog.support.CatalogTestData;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Operaciones HTTP de apoyo para los IT de observabilidad. */
final class ObservabilityTestSupport {

	static final JsonMapper MAPPER = JsonMapper.builder().build();

	private final RestTestClient client;

	private final TestTokens tokens;

	private final CatalogTestData catalog;

	ObservabilityTestSupport(RestTestClient client, TestTokens tokens, JdbcClient jdbc) {
		this.client = client;
		this.tokens = tokens;
		this.catalog = new CatalogTestData(jdbc);
	}

	String adminToken() {
		return this.tokens.token("00000000-0000-0000-0000-0000000000a1", List.of("ADMIN"), "admin@example.com");
	}

	/** Crea un producto por la API de administracion con el {@code X-Request-Id} dado (si no es null). */
	UUID createProduct(String requestId) {
		String suffix = UUID.randomUUID().toString();
		UUID publisher = this.catalog.publisher("Editorial " + suffix);
		UUID author = this.catalog.author("Autor " + suffix);
		UUID genre = this.catalog.genre("Genero " + suffix);
		String body = """
				{"title":"Producto %s","type":"MANGA","synopsis":"Sinopsis","authorIds":["%s"],"publisherId":"%s",\
				"genreIds":["%s"],"language":"es","pageCount":192,"publicationDate":"2024-01-15","price":9990,\
				"coverUrl":"https://covers.example/cover.jpg"}
				""".formatted(suffix, author, publisher, genre);
		RestTestClient.RequestBodySpec request = this.client.post()
			.uri("/api/v1/admin/products")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken())
			.contentType(MediaType.APPLICATION_JSON);
		if (requestId != null) {
			request.header("X-Request-Id", requestId);
		}
		EntityExchangeResult<String> created = request.body(body).exchange().returnResult(String.class);
		assertThat(created.getStatus().value()).as(created.getResponseBody()).isEqualTo(201);
		JsonNode json = MAPPER.readTree(created.getResponseBody());
		return UUID.fromString(json.path("id").asString());
	}

}
