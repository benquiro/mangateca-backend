package com.mangateca.api.catalog.application.query;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.springframework.cache.CacheManager;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** US4 / FR-008, R8: productos relacionados (serie, autor, género), sin repetidos, hasta 12 y solo publicados. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@TestPropertySource(properties = "spring.cache.type=caffeine")
class RelatedProductServiceIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final Instant BASE = Instant.parse("2026-01-01T00:00:00Z");

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private CacheManager cacheManager;

	private CatalogTestData data;

	private UUID publisher;

	@BeforeEach
	void setUp() {
		this.data = new CatalogTestData(this.jdbc);
		clear();
		this.publisher = this.data.publisher("Editorial");
	}

	@AfterEach
	void tearDown() {
		clear();
	}

	private void clear() {
		this.data.clear();
		this.cacheManager.getCacheNames().forEach(name -> this.cacheManager.getCache(name).clear());
	}

	@Test
	@DisplayName("US4 escenario 3: serie por volumen, luego autor y luego género por publicación reciente, sin repetidos ni el propio")
	void shouldOrderBySeriesThenAuthorThenGenre() {
		UUID series = this.data.series("Serie", "d");
		UUID author = this.data.author("Autor");
		UUID genre = this.data.genre("Género");
		UUID current = this.data.product("Tomo 3", this.publisher).series(series, 3).authors(author).genres(genre)
			.createdAt(BASE).insert();
		this.data.product("Tomo 5", this.publisher).series(series, 5).authors(author).genres(genre)
			.createdAt(BASE.plusSeconds(1)).insert();
		this.data.product("Tomo 1", this.publisher).series(series, 1).authors(author).genres(genre)
			.createdAt(BASE.plusSeconds(2)).insert();
		this.data.product("Del autor viejo", this.publisher).authors(author).createdAt(BASE.plusSeconds(3)).insert();
		this.data.product("Del autor nuevo", this.publisher).authors(author).createdAt(BASE.plusSeconds(4)).insert();
		this.data.product("Del género viejo", this.publisher).genres(genre).createdAt(BASE.plusSeconds(5)).insert();
		this.data.product("Del género nuevo", this.publisher).genres(genre).createdAt(BASE.plusSeconds(6)).insert();
		this.data.product("Sin relación", this.publisher).createdAt(BASE.plusSeconds(7)).insert();

		List<String> titles = titlesOf(related(current));

		assertThat(titles).containsExactly("Tomo 1", "Tomo 5", "Del autor nuevo", "Del autor viejo",
				"Del género nuevo", "Del género viejo");
	}

	@Test
	@DisplayName("US4 escenario 3: devuelve como máximo 12")
	void shouldReturnAtMostTwelve() {
		UUID author = this.data.author("Autor");
		UUID current = this.data.product("Actual", this.publisher).authors(author).insert();
		for (int i = 0; i < 15; i++) {
			this.data.product("Hermano " + i, this.publisher).authors(author).createdAt(BASE.plusSeconds(i)).insert();
		}

		assertThat(related(current)).hasSize(12);
	}

	@Test
	@DisplayName("US4 escenario 4: un producto sin relación devuelve la lista vacía")
	void shouldReturnEmptyListWhenNothingIsRelated() {
		UUID current = this.data.product("Aislado", this.publisher).authors(this.data.author("Solo")).insert();
		this.data.product("Otro", this.publisher).authors(this.data.author("Otro autor")).insert();

		assertThat(related(current)).isEmpty();
	}

	@Test
	@DisplayName("US4 escenario 5: un producto no publicado responde 404 igual que su ficha")
	void shouldReturn404ForUnpublishedOrUnknownProduct() {
		UUID draft = this.data.product("Borrador", this.publisher).status(PublicationStatus.DRAFT).insert();

		assertThat(status("/api/v1/products/" + draft + "/related")).isEqualTo(404);
		assertThat(status("/api/v1/products/" + UUID.randomUUID() + "/related")).isEqualTo(404);
		assertThat(status("/api/v1/products/" + draft)).isEqualTo(404);
	}

	@Test
	@DisplayName("US4 / FR-008: tomos, títulos del autor o del género no publicados nunca aparecen")
	void shouldNeverIncludeUnpublishedProducts() {
		UUID series = this.data.series("Serie", "d");
		UUID author = this.data.author("Autor");
		UUID genre = this.data.genre("Género");
		UUID current = this.data.product("Actual", this.publisher).series(series, 1).authors(author).genres(genre)
			.insert();
		this.data.product("Tomo borrador", this.publisher).series(series, 2).status(PublicationStatus.DRAFT).insert();
		this.data.product("Autor retirado", this.publisher).authors(author).status(PublicationStatus.UNPUBLISHED)
			.insert();
		this.data.product("Género borrador", this.publisher).genres(genre).status(PublicationStatus.DRAFT).insert();

		assertThat(related(current)).isEmpty();
	}

	@Test
	@DisplayName("US4 / edge case: al retirar un producto que ya salía en una respuesta cacheada, la siguiente petición lo omite")
	void shouldDropProductWithdrawnAfterCachedResponse() {
		UUID author = this.data.author("Autor");
		UUID current = this.data.product("Actual", this.publisher).authors(author).insert();
		UUID sibling = this.data.product("Hermano", this.publisher).authors(author).createdAt(BASE).insert();
		assertThat(titlesOf(related(current))).containsExactly("Hermano");

		withdraw(sibling);

		assertThat(related(current)).isEmpty();
	}

	@Test
	@DisplayName("US4 / FR-008: cada tarjeta trae valoración y available como en el listado")
	void shouldCompleteCardsWithRatingAndAvailability() {
		UUID author = this.data.author("Autor");
		UUID current = this.data.product("Actual", this.publisher).authors(author).insert();
		UUID stocked = this.data.product("Con stock", this.publisher).authors(author).createdAt(BASE).insert();
		UUID empty = this.data.product("Sin stock", this.publisher).authors(author).createdAt(BASE.plusSeconds(1))
			.insert();
		this.data.metrics(stocked, true, 0, 0, 0);
		this.data.metrics(empty, false, 0, 0, 0);

		List<JsonNode> cards = related(current);

		assertThat(cards).extracting(card -> card.path("title").asString()).containsExactly("Sin stock", "Con stock");
		assertThat(cards.get(0).path("available").asBoolean()).isFalse();
		assertThat(cards.get(1).path("available").asBoolean()).isTrue();
		assertThat(cards).allSatisfy(card -> {
			assertThat(card.has("rating")).isTrue();
			assertThat(card.has("price")).isTrue();
			assertThat(card.has("authors")).isTrue();
		});
	}

	private List<JsonNode> related(UUID id) {
		EntityExchangeResult<String> result = this.client.get()
			.uri("/api/v1/products/" + id + "/related")
			.exchange()
			.returnResult(String.class);
		assertThat(result.getStatus().value()).isEqualTo(200);
		List<JsonNode> cards = new ArrayList<>();
		MAPPER.readTree(result.getResponseBody()).forEach(cards::add);
		return cards;
	}

	private static List<String> titlesOf(List<JsonNode> cards) {
		return cards.stream().map(card -> card.path("title").asString()).toList();
	}

	private int status(String uri) {
		return this.client.get().uri(uri).exchange().returnResult(String.class).getStatus().value();
	}

	private void withdraw(UUID productId) {
		String admin = this.tokens.token("00000000-0000-0000-0000-0000000000a1", List.of("ADMIN"), "admin@example.com");
		EntityExchangeResult<String> current = this.client.get()
			.uri("/api/v1/admin/products/" + productId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
			.exchange()
			.returnResult(String.class);
		int version = MAPPER.readTree(current.getResponseBody()).path("version").asInt();
		int status = this.client.put()
			.uri("/api/v1/admin/products/" + productId + "/status")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
			.contentType(MediaType.APPLICATION_JSON)
			.body("{\"status\":\"UNPUBLISHED\",\"version\":" + version + "}")
			.exchange()
			.returnResult(String.class)
			.getStatus()
			.value();
		assertThat(status).isEqualTo(200);
	}

}
