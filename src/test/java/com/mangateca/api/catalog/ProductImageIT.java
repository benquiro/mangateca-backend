package com.mangateca.api.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.EntityManagerFactory;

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
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.catalog.support.QueryCounter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** US8 / FR-020: galería de hasta 10 imágenes ordenadas por producto, reemplazada por completo. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@TestPropertySource(properties = { "spring.cache.type=caffeine",
		"spring.jpa.properties.hibernate.generate_statistics=true" })
class ProductImageIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private CacheManager cacheManager;

	@Autowired
	private EntityManagerFactory entityManagerFactory;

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
		clearCaches();
	}

	private void clearCaches() {
		this.cacheManager.getCacheNames().forEach(name -> this.cacheManager.getCache(name).clear());
	}

	@Test
	@DisplayName("US8 escenario 1: la ficha devuelve las imágenes en el orden guardado con su altText, además de la portada")
	void shouldReturnImagesInOrderWithAltTextBesideCover() {
		UUID product = product("Con galería");

		EntityExchangeResult<String> saved = put(product, body(3));
		JsonNode detail = get("/api/v1/products/" + product);

		assertThat(saved.getStatus().value()).as(saved.getResponseBody()).isEqualTo(200);
		assertThat(detail.path("coverUrl").asString()).startsWith("https://");
		JsonNode images = detail.path("images");
		assertThat(images).hasSize(3);
		for (int i = 0; i < 3; i++) {
			assertThat(images.get(i).path("url").asString()).isEqualTo(url(i));
			assertThat(images.get(i).path("altText").asString()).isEqualTo("Imagen " + i);
		}
	}

	@Test
	@DisplayName("US8 escenario 2: un producto sin galería devuelve images como lista vacía")
	void shouldReturnEmptyListWhenProductHasNoImages() {
		UUID product = product("Sin galería");

		JsonNode detail = get("/api/v1/products/" + product);

		assertThat(detail.has("images")).isTrue();
		assertThat(detail.path("images").isArray()).isTrue();
		assertThat(detail.path("images")).isEmpty();
	}

	@Test
	@DisplayName("US8 escenario 3: 11 imágenes, URL no https o altText vacío o largo responden 400 y no cambian la galería")
	void shouldRejectInvalidGalleries() {
		UUID product = product("Validaciones");
		assertThat(put(product, body(2)).getStatus().value()).isEqualTo(200);

		EntityExchangeResult<String> eleven = put(product, body(11));
		EntityExchangeResult<String> http = put(product,
				"{\"images\":[{\"url\":\"http://cdn.example.com/a.jpg\",\"altText\":\"a\"}]}");
		EntityExchangeResult<String> blank = put(product,
				"{\"images\":[{\"url\":\"https://cdn.example.com/a.jpg\",\"altText\":\"  \"}]}");
		EntityExchangeResult<String> missing = put(product, "{\"images\":[{\"url\":\"https://cdn.example.com/a.jpg\"}]}");
		EntityExchangeResult<String> tooLong = put(product,
				"{\"images\":[{\"url\":\"https://cdn.example.com/a.jpg\",\"altText\":\"" + "x".repeat(301) + "\"}]}");
		EntityExchangeResult<String> nullList = put(product, "{}");

		for (EntityExchangeResult<String> rejected : List.of(eleven, http, blank, missing, tooLong, nullList)) {
			assertThat(rejected.getStatus().value()).as(rejected.getResponseBody()).isEqualTo(400);
		}
		assertThat(get("/api/v1/products/" + product).path("images")).hasSize(2);
	}

	@Test
	@DisplayName("Hasta 10 imágenes es válido; una lista vacía borra la galería")
	void shouldAcceptTenAndClearWithEmptyList() {
		UUID product = product("Diez");

		assertThat(put(product, body(10)).getStatus().value()).isEqualTo(200);
		assertThat(get("/api/v1/products/" + product).path("images")).hasSize(10);

		assertThat(put(product, "{\"images\":[]}").getStatus().value()).isEqualTo(200);
		assertThat(get("/api/v1/products/" + product).path("images")).isEmpty();
	}

	@Test
	@DisplayName("Reemplazo completo: la nueva lista sustituye a la anterior y el orden enviado es el que se sirve")
	void shouldReplaceWholeGalleryAndKeepSentOrder() {
		UUID product = product("Reemplazo");
		assertThat(put(product, body(4)).getStatus().value()).isEqualTo(200);

		String reordered = "{\"images\":[{\"url\":\"https://cdn.example.com/z.jpg\",\"altText\":\"Z\"},"
				+ "{\"url\":\"https://cdn.example.com/a.jpg\",\"altText\":\"A\"}]}";
		EntityExchangeResult<String> replaced = put(product, reordered);
		JsonNode images = get("/api/v1/products/" + product).path("images");

		assertThat(replaced.getStatus().value()).as(replaced.getResponseBody()).isEqualTo(200);
		assertThat(images).hasSize(2);
		assertThat(images.get(0).path("altText").asString()).isEqualTo("Z");
		assertThat(images.get(1).path("altText").asString()).isEqualTo("A");
		assertThat(this.jdbc.sql("SELECT count(*) FROM product_images WHERE product_id = ?")
			.param(product)
			.query(Long.class)
			.single()).isEqualTo(2);
	}

	@Test
	@DisplayName("Un producto inexistente responde 404")
	void shouldRespondNotFoundForUnknownProduct() {
		assertThat(put(UUID.randomUUID(), body(1)).getStatus().value()).isEqualTo(404);
	}

	@Test
	@DisplayName("Cambiar la galería invalida la ficha cacheada")
	void shouldInvalidateCachedDetailWhenGalleryChanges() {
		UUID product = product("Caché");
		assertThat(get("/api/v1/products/" + product).path("images")).isEmpty();

		assertThat(put(product, body(2)).getStatus().value()).isEqualTo(200);

		assertThat(get("/api/v1/products/" + product).path("images")).hasSize(2);
	}

	@Test
	@DisplayName("Sin N+1: la ficha con 10 imágenes ejecuta las mismas sentencias que con 1")
	void shouldNotIssueOneStatementPerImage() {
		UUID one = product("Una");
		UUID ten = product("Diez imágenes");
		assertThat(put(one, body(1)).getStatus().value()).isEqualTo(200);
		assertThat(put(ten, body(10)).getStatus().value()).isEqualTo(200);
		clearCaches();
		QueryCounter counter = new QueryCounter(this.entityManagerFactory);

		counter.reset();
		get("/api/v1/products/" + one);
		long withOne = counter.count();
		clearCaches();
		counter.reset();
		get("/api/v1/products/" + ten);
		long withTen = counter.count();

		assertThat(withTen).isEqualTo(withOne);
	}

	private UUID product(String title) {
		return this.data.product(title, this.publisher).price(10000).insert();
	}

	private static String url(int index) {
		return "https://cdn.example.com/galeria/" + index + ".jpg";
	}

	private static String body(int count) {
		List<String> items = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			items.add("{\"url\":\"" + url(i) + "\",\"altText\":\"Imagen " + i + "\"}");
		}
		return "{\"images\":[" + String.join(",", items) + "]}";
	}

	private EntityExchangeResult<String> put(UUID product, String body) {
		String token = this.tokens.token("00000000-0000-0000-0000-0000000000a1", List.of("ADMIN"), "admin@example.com");
		return this.client.put()
			.uri("/api/v1/admin/products/" + product + "/images")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
			.contentType(MediaType.APPLICATION_JSON)
			.body(body)
			.exchange()
			.returnResult(String.class);
	}

	private JsonNode get(String uri) {
		EntityExchangeResult<String> result = this.client.get().uri(uri).exchange().returnResult(String.class);
		assertThat(result.getStatus().value()).as(uri).isEqualTo(200);
		return MAPPER.readTree(result.getResponseBody());
	}

}
