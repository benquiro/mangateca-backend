package com.mangateca.api.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import jakarta.persistence.EntityManagerFactory;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.application.CatalogCache;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.catalog.support.QueryCounter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Feature 025: caché de las lecturas públicas del catálogo (US1), frescura inmediata tras cada cambio (US2) y
 * métricas (US5). Contexto propio con la caché activada y las estadísticas de Hibernate encendidas: «no consulta la
 * base» significa cero sentencias preparadas durante la petición.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@TestPropertySource(properties = { "spring.cache.type=caffeine",
		"spring.jpa.properties.hibernate.generate_statistics=true", "mangateca.observability.metrics.password=collector-pass",
		"management.prometheus.metrics.export.enabled=true" })
class CatalogCacheIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final List<String> CACHES = List.of("catalog.product-pages", "catalog.product-details",
			"catalog.series-volumes", "catalog.series-details", "catalog.classification-pages",
			"review.product-ratings");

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

	@Autowired
	private CatalogCache catalogCache;

	private CatalogTestData data;

	private QueryCounter queries;

	private UUID publisher;

	private UUID genre;

	private UUID author;

	private UUID series;

	private UUID volume1;

	private UUID volume2;

	@BeforeEach
	void setUp() {
		this.data = new CatalogTestData(this.jdbc);
		this.queries = new QueryCounter(this.entityManagerFactory);
		this.data.clear();
		clearCaches();
		this.publisher = this.data.publisher("Editorial Cache");
		this.genre = this.data.genre("Genero Cache");
		this.author = this.data.author("Autor Cache");
		this.series = this.data.series("Serie Cache", "Descripcion");
		this.volume1 = this.data.product("Volumen 1", this.publisher)
			.authors(this.author)
			.genres(this.genre)
			.series(this.series, 1)
			.price(10_000)
			.insert();
		this.volume2 = this.data.product("Volumen 2", this.publisher)
			.authors(this.author)
			.genres(this.genre)
			.series(this.series, 2)
			.price(12_000)
			.insert();
	}

	@AfterEach
	void tearDown() {
		this.jdbc.sql("DELETE FROM cart_items").update();
		this.jdbc.sql("DELETE FROM carts").update();
		this.data.clear();
		clearCaches();
	}

	// ---------------------------------------------------------------------------------------------------------
	// US1: lecturas repetidas desde la caché
	// ---------------------------------------------------------------------------------------------------------

	@Test
	@DisplayName("US1-1..3: listado, detalle, menus, serie y volumenes pedidos dos veces: cuerpo igual y la segunda sin consultar la base")
	void shouldServeRepeatedReadsFromCache() {
		for (String uri : repeatedReads()) {
			assertServedFromCacheOnSecondRead(uri, null);
		}
	}

	@Test
	@DisplayName("US1-4 / FR-006: anonimo y autenticado reciben lo mismo y la lectura del segundo sale de la caché")
	void shouldServeSameCachedResponseToAnonymousAndAuthenticated() {
		String uri = "/api/v1/products?size=5";
		String anonymous = get(uri, null).getResponseBody();

		this.queries.reset();
		EntityExchangeResult<String> customer = get(uri, customerToken());

		assertThat(customer.getResponseBody()).isEqualTo(anonymous);
		assertThat(this.queries.count()).as("solo la marca de disponibilidad, que nunca se cachea (FR-005)")
			.isEqualTo(1);
	}

	@Test
	@DisplayName("US1-5 / FR-007: parametros invalidos responden lo de siempre y no dejan entrada; 404 no se guarda")
	void shouldNotStoreErrors() {
		long before = nativeSize("catalog.product-pages");

		EntityExchangeResult<String> invalid = get("/api/v1/products?size=1000", null);
		EntityExchangeResult<String> negativePage = get("/api/v1/products?page=-1", null);

		assertThat(invalid.getStatus().value()).isEqualTo(400);
		assertThat(negativePage.getStatus().value()).isEqualTo(400);
		assertThat(nativeSize("catalog.product-pages")).isEqualTo(before);

		String missing = "/api/v1/products/" + UUID.randomUUID();
		for (int attempt = 0; attempt < 2; attempt++) {
			this.queries.reset();
			assertThat(get(missing, null).getStatus().value()).isEqualTo(404);
			assertThat(this.queries.count()).isPositive();
		}
		String draft = this.data.product("Borrador", this.publisher)
			.status(PublicationStatus.DRAFT)
			.authors(this.author)
			.genres(this.genre)
			.insert()
			.toString();
		this.queries.reset();
		assertThat(get("/api/v1/products/" + draft, null).getStatus().value()).isEqualTo(404);
		assertThat(this.queries.count()).isPositive();
	}

	@Test
	@DisplayName("Caso borde: una pagina mas alla de la ultima es una pagina vacia y tambien sale de la caché")
	void shouldCachePageBeyondTheLastOne() {
		String uri = "/api/v1/products?page=50&size=20";

		assertThat(json(get(uri, null)).path("content")).isEmpty();
		this.queries.reset();
		assertThat(get(uri, null).getStatus().value()).isEqualTo(200);
		assertThat(this.queries.count()).isZero();
	}

	// ---------------------------------------------------------------------------------------------------------
	// US2: frescura inmediata
	// ---------------------------------------------------------------------------------------------------------

	@Test
	@DisplayName("US2-1: cambiar el precio con PUT se ve en el detalle y en el listado")
	void shouldShowNewPriceAfterReplace() {
		warm("/api/v1/products/" + this.volume1, "/api/v1/products?size=5");

		EntityExchangeResult<String> put = adminSend(HttpMethod.PUT, "/api/v1/admin/products/" + this.volume1,
				productBody("Volumen 1", 15_000, this.volume1Version(), 1));

		assertThat(put.getStatus().value()).isEqualTo(200);
		assertThat(json(get("/api/v1/products/" + this.volume1, null)).path("price").asLong()).isEqualTo(15_000);
		assertThat(priceInList("Volumen 1")).isEqualTo(15_000);
	}

	@Test
	@DisplayName("031 FR-011: editar el título por administración refleja el nivel nuevo en la siguiente búsqueda")
	void shouldReflectUpdatedTitleInRelevanceOrderOnNextSearch() {
		warm("/api/v1/products?q=Especial");
		EntityExchangeResult<String> put = adminSend(HttpMethod.PUT, "/api/v1/admin/products/" + this.volume1,
				productBody("Especial", 10_000, this.volume1Version(), 1));
		assertThat(put.getStatus().value()).isEqualTo(200);

		EntityExchangeResult<String> putTwo = adminSend(HttpMethod.PUT, "/api/v1/admin/products/" + this.volume2,
				productBody("Edición Especial", 12_000, versionOf(this.volume2), 2));
		assertThat(putTwo.getStatus().value()).isEqualTo(200);

		assertThat(titles("/api/v1/products?q=Especial")).containsExactly("Especial", "Edición Especial");
	}

	@Test
	@DisplayName("US2-2 y caso borde: PUBLISHED -> UNPUBLISHED -> PUBLISHED se refleja en cada paso en detalle, listado, busqueda y serie")
	void shouldReflectEveryPublicationStatusChange() {
		String detail = "/api/v1/products/" + this.volume2;
		warm(detail, "/api/v1/products?size=5", "/api/v1/products?q=Volumen", "/api/v1/series/" + this.series + "/volumes");

		long version = changeStatus(this.volume2, "UNPUBLISHED", 0);
		assertThat(get(detail, null).getStatus().value()).isEqualTo(404);
		assertThat(titles("/api/v1/products?size=5")).doesNotContain("Volumen 2");
		assertThat(titles("/api/v1/products?q=Volumen")).doesNotContain("Volumen 2");
		assertThat(titles("/api/v1/series/" + this.series + "/volumes")).containsExactly("Volumen 1");

		changeStatus(this.volume2, "PUBLISHED", version);
		assertThat(get(detail, null).getStatus().value()).isEqualTo(200);
		assertThat(titles("/api/v1/products?size=5")).contains("Volumen 2");
		assertThat(titles("/api/v1/series/" + this.series + "/volumes")).containsExactly("Volumen 1", "Volumen 2");
	}

	@Test
	@DisplayName("US2-3: publicar un borrador lo muestra en listado, serie y menus que antes no lo incluian")
	void shouldShowPublishedDraftInListingsAndMenus() {
		UUID newGenre = this.data.genre("Genero Nuevo");
		UUID draft = this.data.product("Borrador Nuevo", this.publisher)
			.status(PublicationStatus.DRAFT)
			.authors(this.author)
			.genres(newGenre)
			.insert();
		warm("/api/v1/products?size=5", "/api/v1/genres");
		assertThat(names("/api/v1/genres")).containsExactly("Genero Cache");

		changeStatus(draft, "PUBLISHED", 0);

		assertThat(titles("/api/v1/products?size=5")).contains("Borrador Nuevo");
		assertThat(names("/api/v1/genres")).containsExactlyInAnyOrder("Genero Cache", "Genero Nuevo");
	}

	@Test
	@DisplayName("US2-4: renombrar genero, autor, editorial y serie se ve en menus, listados y detalles")
	void shouldReflectClassificationRenames() {
		warm("/api/v1/genres", "/api/v1/authors", "/api/v1/publishers", "/api/v1/series", "/api/v1/series/" + this.series,
				"/api/v1/products/" + this.volume1);

		assertThat(adminSend(HttpMethod.PUT, "/api/v1/admin/genres/" + this.genre, Map.of("name", "Genero Renombrado"))
			.getStatus()
			.value()).isEqualTo(200);
		adminSend(HttpMethod.PUT, "/api/v1/admin/authors/" + this.author, Map.of("name", "Autor Renombrado"));
		adminSend(HttpMethod.PUT, "/api/v1/admin/publishers/" + this.publisher, Map.of("name", "Editorial Renombrada"));
		adminSend(HttpMethod.PUT, "/api/v1/admin/series/" + this.series,
				Map.of("name", "Serie Renombrada", "description", "Nueva descripcion"));

		assertThat(names("/api/v1/genres")).containsExactly("Genero Renombrado");
		assertThat(names("/api/v1/authors")).containsExactly("Autor Renombrado");
		assertThat(names("/api/v1/publishers")).containsExactly("Editorial Renombrada");
		assertThat(json(get("/api/v1/series/" + this.series, null)).path("name").asString())
			.isEqualTo("Serie Renombrada");
		JsonNode detail = json(get("/api/v1/products/" + this.volume1, null));
		assertThat(detail.path("publisher").path("name").asString()).isEqualTo("Editorial Renombrada");
		assertThat(detail.path("authors").get(0).path("name").asString()).isEqualTo("Autor Renombrado");
		assertThat(detail.path("genres").get(0).path("name").asString()).isEqualTo("Genero Renombrado");
		assertThat(detail.path("series").path("name").asString()).isEqualTo("Serie Renombrada");
	}

	@Test
	@DisplayName("US2-4: borrar una clasificacion sin uso confirma el cambio e invalida la caché del catalogo")
	void shouldInvalidateAfterDeletingAnUnusedClassification() {
		UUID unused = this.data.genre("Genero Sin Uso");
		warm("/api/v1/products?size=5");

		assertThat(adminSend(HttpMethod.DELETE, "/api/v1/admin/genres/" + unused, null).getStatus().value())
			.isEqualTo(204);

		this.queries.reset();
		get("/api/v1/products?size=5", null);
		assertThat(this.queries.count()).as("la lectura posterior al cambio vuelve a la base").isPositive();
	}

	@Test
	@DisplayName("US2-4 / FR-003 / FR-010a: crear un producto, eliminar un borrador y eliminar autor, editorial y serie sin uso incrementan la generación y la lectura siguiente consulta la base")
	void shouldInvalidateOnCreateAndOnEveryDelete() {
		String listing = "/api/v1/products?size=5";
		String seriesList = "/api/v1/series";

		// Crear un producto (queda en DRAFT; el catálogo público no cambia, pero la entrada anterior ya no vale).
		warm(listing);
		long generation = this.catalogCache.generation();
		EntityExchangeResult<String> created = adminSend(HttpMethod.POST, "/api/v1/admin/products",
				productBody("Volumen 3", 9_000, 0, 3));
		assertThat(created.getStatus().value()).isEqualTo(201);
		assertFreshRead(listing, generation);
		assertThat(titles(listing)).doesNotContain("Volumen 3");

		// Eliminar un borrador.
		UUID draft = this.data.product("Borrador Eliminar", this.publisher)
			.status(PublicationStatus.DRAFT)
			.authors(this.author)
			.genres(this.genre)
			.insert();
		warm(listing);
		generation = this.catalogCache.generation();
		assertThat(adminSend(HttpMethod.DELETE, "/api/v1/admin/products/" + draft + "?version=0", null).getStatus()
			.value()).isEqualTo(204);
		assertFreshRead(listing, generation);
		assertThat(get("/api/v1/admin/products/" + draft, adminToken()).getStatus().value()).isEqualTo(404);

		// Eliminar un autor, una editorial y una serie que ningún producto usa.
		UUID unusedAuthor = this.data.author("Autor Sin Uso");
		warm("/api/v1/authors");
		generation = this.catalogCache.generation();
		assertThat(adminSend(HttpMethod.DELETE, "/api/v1/admin/authors/" + unusedAuthor, null).getStatus().value())
			.isEqualTo(204);
		assertFreshRead("/api/v1/authors", generation);
		assertThat(names("/api/v1/authors")).containsExactly("Autor Cache");

		UUID unusedPublisher = this.data.publisher("Editorial Sin Uso");
		warm("/api/v1/publishers");
		generation = this.catalogCache.generation();
		assertThat(adminSend(HttpMethod.DELETE, "/api/v1/admin/publishers/" + unusedPublisher, null).getStatus()
			.value()).isEqualTo(204);
		assertFreshRead("/api/v1/publishers", generation);
		assertThat(names("/api/v1/publishers")).containsExactly("Editorial Cache");

		UUID unusedSeries = this.data.series("Serie Sin Uso", "Descripcion");
		warm(seriesList);
		generation = this.catalogCache.generation();
		assertThat(adminSend(HttpMethod.DELETE, "/api/v1/admin/series/" + unusedSeries, null).getStatus().value())
			.isEqualTo(204);
		assertFreshRead(seriesList, generation);
		assertThat(names(seriesList)).containsExactly("Serie Cache");
	}

	@Test
	@DisplayName("FR-004: un PUT con version obsoleta responde 409 y no altera la caché")
	void shouldNotInvalidateWhenWriteFails() {
		String uri = "/api/v1/products/" + this.volume1;
		String before = get(uri, null).getResponseBody();

		EntityExchangeResult<String> stale = adminSend(HttpMethod.PUT, "/api/v1/admin/products/" + this.volume1,
				productBody("Volumen 1", 99_000, 99, 1));

		assertThat(stale.getStatus().value()).isEqualTo(409);
		this.queries.reset();
		assertThat(get(uri, null).getResponseBody()).isEqualTo(before);
		// Solo la lectura de disponibilidad (nunca cacheada, FR-005); la ficha sale de la caché.
		assertThat(this.queries.count()).isEqualTo(1);
	}

	@Test
	@DisplayName("US2-6 / FR-008: la disponibilidad de stock no se cachea: cada lectura consulta y refleja el ajuste")
	void shouldNeverCacheStockAvailability() {
		setStock(this.volume1, 7);
		String uri = "/api/v1/stock-availabilities?productIds=" + this.volume1;

		this.queries.reset();
		String first = get(uri, null).getResponseBody();
		assertThat(this.queries.count()).isPositive();
		setStock(this.volume1, 0);

		this.queries.reset();
		String second = get(uri, null).getResponseBody();
		assertThat(this.queries.count()).isPositive();
		assertThat(second).isNotEqualTo(first);
	}

	@Test
	@DisplayName("FR-008: con el detalle en cache, cambiar el precio y agregar al carrito usa el precio nuevo; tras despublicar, el carrito lo rechaza")
	void shouldNotUseCachedCatalogDataInCart() {
		setStock(this.volume1, 10);
		warm("/api/v1/products/" + this.volume1);
		long version = volume1Version();
		adminSend(HttpMethod.PUT, "/api/v1/admin/products/" + this.volume1, productBody("Volumen 1", 20_000, version, 1));

		EntityExchangeResult<String> add = send(HttpMethod.POST, "/api/v1/carts/me/items",
				Map.of("productId", this.volume1, "quantity", 1), customerToken());
		assertThat(add.getStatus().value()).isEqualTo(200);
		assertThat(json(add).path("productsSubtotal").asLong()).isEqualTo(20_000);
		assertThat(json(add).path("total").asLong()).isEqualTo(23_990);

		changeStatus(this.volume1, "UNPUBLISHED", version + 1);
		EntityExchangeResult<String> again = send(HttpMethod.POST, "/api/v1/carts/me/items",
				Map.of("productId", this.volume1, "quantity", 1), customerToken());
		assertThat(again.getStatus().value()).isEqualTo(404);
	}

	// ---------------------------------------------------------------------------------------------------------
	// US5: métricas
	// ---------------------------------------------------------------------------------------------------------

	@Test
	@DisplayName("US5-1/2 / FR-019 / FR-020: las seis caches publican hit, miss, descartes y tamaño, sin datos de usuarios ni ids")
	void shouldPublishCacheMetrics() {
		for (String uri : repeatedReads()) {
			get(uri, null);
			get(uri, null);
		}

		String body = this.client.get()
			.uri("/actuator/prometheus")
			.headers(h -> h.setBasicAuth("metrics", "collector-pass"))
			.exchange()
			.returnResult(String.class)
			.getResponseBody();

		assertThat(body).isNotNull();
		for (String cache : CACHES) {
			assertThat(body).as("cache %s", cache).contains("cache_size{").contains("cache=\"" + cache + "\"");
		}
		assertThat(body).contains("cache_gets_total{").contains("result=\"hit\"").contains("result=\"miss\"");
		assertThat(body).contains("cache_evictions_total{");
		body.lines().filter(line -> line.startsWith("cache_")).forEach(line -> {
			assertThat(line).doesNotContain(this.volume1.toString()).doesNotContain("Volumen");
			String labels = line.substring(line.indexOf('{') + 1, line.indexOf('}'));
			for (String label : labels.split(",")) {
				assertThat(label.substring(0, label.indexOf('='))).isIn("cache", "cache_manager", "name", "result");
			}
		});
	}

	// ---------------------------------------------------------------------------------------------------------
	// Soporte
	// ---------------------------------------------------------------------------------------------------------

	private List<String> repeatedReads() {
		return List.of("/api/v1/products?size=5", "/api/v1/products?size=5&sort=title,desc",
				"/api/v1/products?q=Volumen&size=5", "/api/v1/products/" + this.volume1, "/api/v1/genres",
				"/api/v1/authors", "/api/v1/publishers", "/api/v1/series", "/api/v1/series/" + this.series,
				"/api/v1/series/" + this.series + "/volumes");
	}

	private void assertServedFromCacheOnSecondRead(String uri, String token) {
		EntityExchangeResult<String> first = get(uri, token);
		assertThat(first.getStatus().value()).as(uri).isEqualTo(200);
		this.queries.reset();
		EntityExchangeResult<String> second = get(uri, token);
		assertThat(second.getStatus().value()).as(uri).isEqualTo(200);
		assertThat(second.getResponseBody()).as(uri).isEqualTo(first.getResponseBody());
		assertThat(this.queries.count()).as("sentencias de la segunda lectura de %s", uri)
			.isEqualTo(availabilityStatements(uri));
	}

	/** Las páginas de tarjetas y la ficha leen la marca de disponibilidad en una consulta aparte, nunca cacheada (FR-005). */
	private static long availabilityStatements(String uri) {
		return uri.startsWith("/api/v1/products?") || uri.endsWith("/volumes") || uri.matches("/api/v1/products/[0-9a-f-]{36}")
				? 1 : 0;
	}

	/** La generación subió tras el cambio y la lectura siguiente vuelve a la base en lugar de servirse de la caché. */
	private void assertFreshRead(String uri, long generationBefore) {
		assertThat(this.catalogCache.generation()).as("generación tras el cambio").isGreaterThan(generationBefore);
		this.queries.reset();
		assertThat(get(uri, null).getStatus().value()).as(uri).isEqualTo(200);
		assertThat(this.queries.count()).as("sentencias de la lectura posterior a un cambio en %s", uri).isPositive();
	}

	private String adminToken() {
		return this.tokens.token("00000000-0000-0000-0000-0000000000a1", List.of("ADMIN"), "admin@example.com");
	}

	private void warm(String... uris) {
		for (String uri : uris) {
			get(uri, null);
		}
	}

	private long volume1Version() {
		return versionOf(this.volume1);
	}

	private long versionOf(UUID id) {
		return this.jdbc.sql("SELECT version FROM products WHERE id = :id").param("id", id).query(Long.class).single();
	}

	private void setStock(UUID productId, int quantity) {
		this.jdbc.sql("""
				INSERT INTO stock_levels (product_id, quantity, version, updated_at) VALUES (:id, :quantity, 0, now())
				ON CONFLICT (product_id) DO UPDATE SET quantity = :quantity
				""").param("id", productId).param("quantity", quantity).update();
	}

	private long changeStatus(UUID productId, String status, long version) {
		EntityExchangeResult<String> result = adminSend(HttpMethod.PUT, "/api/v1/admin/products/" + productId + "/status",
				Map.of("status", status, "version", version));
		assertThat(result.getStatus().value()).isEqualTo(200);
		return json(result).path("version").asLong();
	}

	private Map<String, Object> productBody(String title, long price, long version, int volume) {
		return Map.ofEntries(Map.entry("title", title), Map.entry("type", "MANGA"), Map.entry("synopsis", "Sinopsis"),
				Map.entry("authorIds", List.of(this.author)), Map.entry("publisherId", this.publisher),
				Map.entry("genreIds", List.of(this.genre)), Map.entry("language", "es"), Map.entry("pageCount", 192),
				Map.entry("publicationDate", "2024-01-15"), Map.entry("price", price),
				Map.entry("coverUrl", "https://covers.example/cover.jpg"), Map.entry("seriesId", this.series),
				Map.entry("volumeNumber", volume), Map.entry("version", version));
	}

	private long priceInList(String title) {
		for (JsonNode item : json(get("/api/v1/products?size=5", null)).path("content")) {
			if (title.equals(item.path("title").asString())) {
				return item.path("price").asLong();
			}
		}
		throw new AssertionError("Producto no listado: " + title);
	}

	private List<String> titles(String uri) {
		return json(get(uri, null)).path("content").valueStream().map(n -> n.path("title").asString()).toList();
	}

	private List<String> names(String uri) {
		return json(get(uri, null)).path("content").valueStream().map(n -> n.path("name").asString()).toList();
	}

	private EntityExchangeResult<String> get(String uri, String token) {
		return send(HttpMethod.GET, uri, null, token);
	}

	private EntityExchangeResult<String> adminSend(HttpMethod method, String uri, Object body) {
		return send(method, uri, body, this.tokens.token("00000000-0000-0000-0000-0000000000a1", List.of("ADMIN"),
				"admin@example.com"));
	}

	private EntityExchangeResult<String> send(HttpMethod method, String uri, Object body, String token) {
		RestTestClient.RequestBodySpec spec = this.client.method(method).uri(uri);
		if (token != null) {
			spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
		}
		if (body != null) {
			spec.contentType(MediaType.APPLICATION_JSON).body(MAPPER.writeValueAsString(body));
		}
		return spec.exchange().returnResult(String.class);
	}

	private String customerToken() {
		return this.tokens.token("00000000-0000-0000-0000-0000000000c1", List.of("CUSTOMER"), "cliente@example.com");
	}

	private static JsonNode json(EntityExchangeResult<String> result) {
		return MAPPER.readTree(result.getResponseBody());
	}

	private long nativeSize(String cache) {
		return ((CaffeineCache) this.cacheManager.getCache(cache)).getNativeCache().estimatedSize();
	}

	private void clearCaches() {
		this.cacheManager.getCacheNames().forEach(name -> this.cacheManager.getCache(name).clear());
	}

}
