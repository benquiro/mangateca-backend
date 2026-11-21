package com.mangateca.api.catalog;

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
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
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

/** US6 / FR-015, FR-016: colecciones editoriales con orden explícito, publicación y lectura pública. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@TestPropertySource(properties = "spring.cache.type=caffeine")
class CollectionIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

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
	@DisplayName("US6 escenario 1: la colección publicada devuelve título, descripción, imagen y productos en el orden fijado")
	void shouldServeProductsInTheGivenOrder() {
		UUID a = product("A");
		UUID b = product("B");
		UUID c = product("C");
		String id = createPublished("coleccionismo", 1, "Coleccionismo", List.of(c, a, b));

		JsonNode collection = get("/api/v1/collections/coleccionismo");

		assertThat(collection.path("slug").asString()).isEqualTo("coleccionismo");
		assertThat(collection.path("title").asString()).isEqualTo("Coleccionismo");
		assertThat(collection.path("description").asString()).isEqualTo("Descripción");
		assertThat(collection.path("imageUrl").asString()).isEqualTo("https://img.example/c.jpg");
		assertThat(titles(collection.path("products"))).containsExactly("C", "A", "B");
		assertThat(collection.path("products").get(0).has("price")).isTrue();
		assertThat(admin("/api/v1/admin/collections/" + id, HttpMethod.GET, null).getStatus().value()).isEqualTo(200);
	}

	@Test
	@DisplayName("US6 escenario 2: un producto retirado no aparece y vuelve al republicarse")
	void shouldHideUnpublishedProductsAndShowThemAgainWhenRepublished() {
		UUID a = product("A");
		UUID b = product("B");
		createPublished("destacados", 1, "Destacados", List.of(a, b));

		assertThat(get("/api/v1/collections/destacados").path("products").size()).isEqualTo(2);

		productStatus(b, "UNPUBLISHED", 0);
		assertThat(titles(get("/api/v1/collections/destacados").path("products"))).containsExactly("A");

		productStatus(b, "PUBLISHED", 1);
		assertThat(titles(get("/api/v1/collections/destacados").path("products"))).containsExactly("A", "B");
	}

	@Test
	@DisplayName("US6 escenario 3: una colección en borrador responde 404 y no figura en el listado")
	void shouldNotExposeDraftCollections() {
		UUID a = product("A");
		String id = create("borrador", 1, "Borrador");
		replaceProducts(id, List.of(a));
		assertThat(this.client.get().uri("/api/v1/collections/Slug_Invalido").exchange().returnResult(String.class)
			.getStatus().value()).isEqualTo(404);

		EntityExchangeResult<String> detail = this.client.get().uri("/api/v1/collections/borrador").exchange()
			.returnResult(String.class);

		assertThat(detail.getStatus().value()).isEqualTo(404);
		assertThat(slugs(get("/api/v1/collections"))).doesNotContain("borrador");

		status(id, "PUBLISHED");
		clearCaches();
		assertThat(get("/api/v1/collections/borrador").path("slug").asString()).isEqualTo("borrador");

		status(id, "DRAFT");
		clearCaches();
		assertThat(this.client.get().uri("/api/v1/collections/borrador").exchange().returnResult(String.class)
			.getStatus().value()).isEqualTo(404);
	}

	@Test
	@DisplayName("US6 escenario 4: un slug repetido responde 409 collection-slug-taken al crear y al actualizar")
	void shouldRejectRepeatedSlug() {
		create("uno", 1, "Uno");
		String other = create("dos", 2, "Dos");

		EntityExchangeResult<String> create = admin("/api/v1/admin/collections", HttpMethod.POST, body("uno", 3, "Otro"));
		EntityExchangeResult<String> update = admin("/api/v1/admin/collections/" + other, HttpMethod.PUT,
				body("uno", 2, "Dos"));
		EntityExchangeResult<String> sameSlugOwnRow = admin("/api/v1/admin/collections/" + other, HttpMethod.PUT,
				body("dos", 5, "Dos editada"));

		for (EntityExchangeResult<String> result : List.of(create, update)) {
			assertThat(result.getStatus().value()).isEqualTo(409);
			assertThat(json(result).path("type").asString()).isEqualTo("urn:mangateca:problem:collection-slug-taken");
		}
		assertThat(sameSlugOwnRow.getStatus().value()).isEqualTo(200);
		assertThat(json(sameSlugOwnRow).path("position").asInt()).isEqualTo(5);
	}

	@Test
	@DisplayName("US6 escenario 5 / S19: el listado va por posición; crear o actualizar en una posición ocupada desplaza a las siguientes")
	void shouldListByPositionAndShiftOnCreate() {
		createPublished("tres", 3, "Tres", List.of(product("Tomo A")));
		createPublished("dos", 2, "Dos", List.of(product("Tomo B")));
		createPublished("uno-b", 1, "Uno B", List.of(product("Tomo C")));
		createPublished("uno-a", 1, "Uno A", List.of(product("Tomo D")));

		assertThat(slugs(get("/api/v1/collections"))).containsExactly("uno-a", "uno-b", "dos", "tres");
		assertThat(positions()).containsExactly(1, 2, 3, 4);
		JsonNode summary = get("/api/v1/collections").path("content").get(0);
		assertThat(summary.has("products")).isFalse();
		assertThat(summary.path("position").asInt()).isEqualTo(1);
	}

	@Test
	@DisplayName("S19: PUT /admin/collections/{id}/position mueve en una sola llamada; las posiciones siguen siendo únicas")
	void shouldMoveACollectionAtomically() {
		String a = createPublished("a", 1, "A", List.of(product("Tomo A")));
		String b = createPublished("b", 2, "B", List.of(product("Tomo B")));
		String c = createPublished("c", 3, "C", List.of(product("Tomo C")));
		String d = createPublished("d", 4, "D", List.of(product("Tomo D")));

		// hacia arriba: d pasa a la 2; b y c bajan un puesto (hasta la 4)
		EntityExchangeResult<String> up = move(d, 2);
		assertThat(up.getStatus().value()).isEqualTo(200);
		assertThat(json(up).path("position").asInt()).isEqualTo(2);
		assertThat(slugs(get("/api/v1/collections"))).containsExactly("a", "d", "b", "c");
		assertThat(positions()).doesNotHaveDuplicates();

		// hacia abajo: a pasa a la 4 (ocupada por c): c y las siguientes suben
		move(a, 4);
		assertThat(slugs(get("/api/v1/collections"))).containsExactly("d", "b", "a", "c");
		assertThat(positions()).doesNotHaveDuplicates();

		// a una posición libre y a la propia: no desplaza nada
		move(b, 50);
		EntityExchangeResult<String> same = move(b, 50);
		assertThat(same.getStatus().value()).isEqualTo(200);
		assertThat(slugs(get("/api/v1/collections"))).containsExactly("d", "a", "c", "b");
		assertThat(positions()).doesNotHaveDuplicates();
		assertThat(c).isNotBlank();
	}

	@Test
	@DisplayName("S19: mover valida el cuerpo (400), la colección (404) y es solo para administradores")
	void shouldValidateMove() {
		String id = create("x", 1, "X");

		assertThat(adminPut("/api/v1/admin/collections/" + id + "/position", "{}").getStatus().value()).isEqualTo(400);
		assertThat(adminPut("/api/v1/admin/collections/" + id + "/position", "{\"position\":-1}").getStatus().value())
			.isEqualTo(400);
		assertThat(move(UUID.randomUUID().toString(), 1).getStatus().value()).isEqualTo(404);
		assertThat(this.client.put()
			.uri("/api/v1/admin/collections/" + id + "/position")
			.contentType(MediaType.APPLICATION_JSON)
			.body("{\"position\":2}")
			.exchange()
			.returnResult(String.class)
			.getStatus()
			.value()).isEqualTo(401);
	}

	@Test
	@DisplayName("S19: movimientos simultáneos a la misma posición se serializan: ninguno falla y las posiciones quedan únicas")
	void shouldSerializeConcurrentMoves() throws Exception {
		List<String> ids = new java.util.ArrayList<>();
		for (int i = 1; i <= 6; i++) {
			ids.add(createPublished("c" + i, i, "C" + i, List.of(product("Tomo " + i))));
		}
		java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(6);
		try {
			List<java.util.concurrent.Future<Integer>> results = new java.util.ArrayList<>();
			for (String id : ids) {
				results.add(pool.submit(() -> move(id, 3).getStatus().value()));
			}
			for (java.util.concurrent.Future<Integer> result : results) {
				assertThat(result.get(30, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(200);
			}
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(positions()).hasSize(6).doesNotHaveDuplicates();
	}

	@Test
	@DisplayName("El listado público se pagina con un máximo de 100 por página")
	void shouldPaginateAndRejectOversizedPages() {
		createPublished("a", 1, "A", List.of(product("Tomo 5")));
		createPublished("b", 2, "B", List.of(product("Tomo 6")));
		createPublished("c", 3, "C", List.of(product("Tomo 7")));

		JsonNode page = get("/api/v1/collections?page=1&size=2");

		assertThat(slugs(page)).containsExactly("c");
		assertThat(page.path("page").path("totalElements").asInt()).isEqualTo(3);
		assertThat(page.path("page").path("totalPages").asInt()).isEqualTo(2);
		assertThat(this.client.get().uri("/api/v1/collections?size=101").exchange().returnResult(String.class)
			.getStatus().value()).isEqualTo(400);
	}

	@Test
	@DisplayName("Más de 50 productos, productos repetidos o un slug inválido responden 400; un producto inexistente también")
	void shouldRejectInvalidBodies() {
		String id = create("valida", 1, "Válida");
		List<String> fifty = new ArrayList<>();
		for (int i = 0; i < 51; i++) {
			fifty.add("\"" + UUID.randomUUID() + "\"");
		}
		UUID a = product("A");

		EntityExchangeResult<String> tooMany = admin("/api/v1/admin/collections/" + id + "/products", HttpMethod.PUT,
				"{\"productIds\":[" + String.join(",", fifty) + "]}");
		EntityExchangeResult<String> repeated = admin("/api/v1/admin/collections/" + id + "/products", HttpMethod.PUT,
				"{\"productIds\":[\"" + a + "\",\"" + a + "\"]}");
		EntityExchangeResult<String> unknown = admin("/api/v1/admin/collections/" + id + "/products", HttpMethod.PUT,
				"{\"productIds\":[\"" + UUID.randomUUID() + "\"]}");
		EntityExchangeResult<String> badSlug = admin("/api/v1/admin/collections", HttpMethod.POST,
				body("Slug Inválido", 1, "T"));
		EntityExchangeResult<String> badPosition = admin("/api/v1/admin/collections", HttpMethod.POST,
				"{\"slug\":\"x\",\"title\":\"T\",\"position\":-1}");
		EntityExchangeResult<String> badImage = admin("/api/v1/admin/collections", HttpMethod.POST,
				"{\"slug\":\"x\",\"title\":\"T\",\"position\":1,\"imageUrl\":\"http://img.example/x.jpg\"}");

		for (EntityExchangeResult<String> result : List.of(tooMany, repeated, unknown, badSlug, badPosition, badImage)) {
			assertThat(result.getStatus().value()).isEqualTo(400);
		}
		assertThat(json(badSlug).toString()).contains("slug");
		assertThat(json(badPosition).toString()).contains("position");
		assertThat(json(badImage).toString()).contains("imageUrl");
		assertThat(json(unknown).toString()).contains("productIds");
		assertThat(this.jdbc.sql("SELECT count(*) FROM collection_products").query(Long.class).single()).isZero();
	}

	@Test
	@DisplayName("replaceCollectionProducts devuelve la lista ordenada con cualquier estado, y reemplazar reordena sin choques")
	void shouldReplaceProductListAsStored() {
		UUID a = product("A");
		UUID b = product("B");
		UUID draft = this.data.product("Borrador", this.publisher).status(PublicationStatus.DRAFT).insert();
		String id = create("lista", 1, "Lista");

		JsonNode first = json(replaceProducts(id, List.of(a, b, draft)));
		JsonNode second = json(replaceProducts(id, List.of(draft, b)));
		JsonNode detail = json(admin("/api/v1/admin/collections/" + id, HttpMethod.GET, null));

		assertThat(first.size()).isEqualTo(3);
		assertThat(first.get(2).path("status").asString()).isEqualTo("DRAFT");
		assertThat(second.get(0).path("id").asString()).isEqualTo(draft.toString());
		assertThat(second.size()).isEqualTo(2);
		assertThat(detail.path("products").size()).isEqualTo(2);
		assertThat(detail.path("products").get(1).path("id").asString()).isEqualTo(b.toString());
	}

	@Test
	@DisplayName("Un cambio de la colección se ve en la lectura pública sin esperar a la caducidad de la caché")
	void shouldInvalidatePublicCacheOnAdminChanges() {
		UUID a = product("A");
		String id = createPublished("cache", 1, "Antes", List.of(a));
		assertThat(get("/api/v1/collections/cache").path("title").asString()).isEqualTo("Antes");

		admin("/api/v1/admin/collections/" + id, HttpMethod.PUT, body("cache", 1, "Después"));

		assertThat(get("/api/v1/collections/cache").path("title").asString()).isEqualTo("Después");
		assertThat(admin("/api/v1/admin/collections/" + id, HttpMethod.DELETE, null).getStatus().value())
			.isEqualTo(204);
		assertThat(this.client.get().uri("/api/v1/collections/cache").exchange().returnResult(String.class)
			.getStatus().value()).isEqualTo(404);
		assertThat(admin("/api/v1/admin/collections/" + id, HttpMethod.GET, null).getStatus().value()).isEqualTo(404);
	}

	@Test
	@DisplayName("El listado de administración admite filtrar por estado y muestra borradores")
	void shouldListAdminCollectionsByStatus() {
		createPublished("publicada", 1, "P", List.of(product("Tomo 8")));
		create("borrador", 2, "B");

		JsonNode all = json(admin("/api/v1/admin/collections", HttpMethod.GET, null));
		JsonNode drafts = json(admin("/api/v1/admin/collections?status=DRAFT", HttpMethod.GET, null));

		assertThat(all.path("content").size()).isEqualTo(2);
		assertThat(drafts.path("content").size()).isEqualTo(1);
		assertThat(drafts.path("content").get(0).path("slug").asString()).isEqualTo("borrador");
		assertThat(drafts.path("content").get(0).path("status").asString()).isEqualTo("DRAFT");
	}

	@Test
	@DisplayName("S21: publicar una colección sin productos responde 409 collection-without-products; con productos, 200")
	void shouldRejectPublishingAnEmptyCollection() {
		String id = create("vacia", 1, "Vacía");

		EntityExchangeResult<String> rejected = admin("/api/v1/admin/collections/" + id + "/status", HttpMethod.PUT,
				"{\"status\":\"PUBLISHED\"}");

		assertThat(rejected.getStatus().value()).isEqualTo(409);
		assertThat(json(rejected).path("type").asString())
			.isEqualTo("urn:mangateca:problem:collection-without-products");
		assertThat(json(admin("/api/v1/admin/collections/" + id, HttpMethod.GET, null)).path("status").asString())
			.isEqualTo("DRAFT");
		assertThat(get("/api/v1/collections").path("content")).isEmpty();

		replaceProducts(id, List.of(product("Con producto")));
		status(id, "PUBLISHED");
		status(id, "PUBLISHED");
		assertThat(slugs(get("/api/v1/collections"))).containsExactly("vacia");
		status(id, "DRAFT");
		assertThat(admin("/api/v1/admin/collections/" + id + "/status", HttpMethod.PUT, "{\"status\":\"DRAFT\"}")
			.getStatus().value()).isEqualTo(200);
	}

	private EntityExchangeResult<String> move(String id, int position) {
		return adminPut("/api/v1/admin/collections/" + id + "/position", "{\"position\":" + position + "}");
	}

	private EntityExchangeResult<String> adminPut(String uri, String body) {
		return admin(uri, HttpMethod.PUT, body);
	}

	/** Posiciones de todas las colecciones (cualquier estado), tal como las ve el administrador. */
	private List<Integer> positions() {
		List<Integer> positions = new java.util.ArrayList<>();
		json(admin("/api/v1/admin/collections?size=100", HttpMethod.GET, null)).path("content")
			.forEach(item -> positions.add(item.path("position").asInt()));
		return positions;
	}

	private UUID product(String title) {
		return this.data.product(title, this.publisher).price(1000).insert();
	}

	/** Cambia el estado por la API de administración: así se comprueba que invalida la caché de colecciones. */
	private void productStatus(UUID product, String status, long version) {
		EntityExchangeResult<String> result = admin("/api/v1/admin/products/" + product + "/status", HttpMethod.PUT,
				"{\"status\":\"%s\",\"version\":%d}".formatted(status, version));
		assertThat(result.getStatus().value()).as(result.getResponseBody()).isEqualTo(200);
	}

	private void clearCaches() {
		this.cacheManager.getCacheNames().forEach(name -> this.cacheManager.getCache(name).clear());
	}

	private static String body(String slug, int position, String title) {
		return "{\"slug\":\"%s\",\"title\":\"%s\",\"description\":\"Descripción\",\"imageUrl\":\"https://img.example/c.jpg\",\"position\":%d}"
			.formatted(slug, title, position);
	}

	private String create(String slug, int position, String title) {
		EntityExchangeResult<String> result = admin("/api/v1/admin/collections", HttpMethod.POST,
				body(slug, position, title));
		assertThat(result.getStatus().value()).as(result.getResponseBody()).isEqualTo(201);
		assertThat(json(result).path("status").asString()).isEqualTo("DRAFT");
		return json(result).path("id").asString();
	}

	private String createPublished(String slug, int position, String title, List<UUID> products) {
		String id = create(slug, position, title);
		if (!products.isEmpty()) {
			replaceProducts(id, products);
		}
		status(id, "PUBLISHED");
		return id;
	}

	private void status(String id, String status) {
		EntityExchangeResult<String> result = admin("/api/v1/admin/collections/" + id + "/status", HttpMethod.PUT,
				"{\"status\":\"" + status + "\"}");
		assertThat(result.getStatus().value()).as(result.getResponseBody()).isEqualTo(200);
	}

	private EntityExchangeResult<String> replaceProducts(String id, List<UUID> products) {
		String ids = String.join(",", products.stream().map(p -> "\"" + p + "\"").toList());
		EntityExchangeResult<String> result = admin("/api/v1/admin/collections/" + id + "/products", HttpMethod.PUT,
				"{\"productIds\":[" + ids + "]}");
		assertThat(result.getStatus().value()).as(result.getResponseBody()).isEqualTo(200);
		return result;
	}

	private EntityExchangeResult<String> admin(String uri, HttpMethod method, String body) {
		String token = this.tokens.token("00000000-0000-0000-0000-0000000000a1", List.of("ADMIN"), "admin@example.com");
		RestTestClient.RequestBodySpec request = this.client.method(method)
			.uri(uri)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
		if (body == null) {
			return request.exchange().returnResult(String.class);
		}
		return request.contentType(MediaType.APPLICATION_JSON).body(body).exchange().returnResult(String.class);
	}

	private JsonNode get(String uri) {
		EntityExchangeResult<String> result = this.client.get().uri(uri).exchange().returnResult(String.class);
		assertThat(result.getStatus().value()).as(uri).isEqualTo(200);
		return json(result);
	}

	private static JsonNode json(EntityExchangeResult<String> result) {
		return MAPPER.readTree(result.getResponseBody());
	}

	private static List<String> titles(JsonNode products) {
		List<String> titles = new ArrayList<>();
		products.forEach(p -> titles.add(p.path("title").asString()));
		return titles;
	}

	private static List<String> slugs(JsonNode page) {
		List<String> slugs = new ArrayList<>();
		page.path("content").forEach(c -> slugs.add(c.path("slug").asString()));
		return slugs;
	}

}
