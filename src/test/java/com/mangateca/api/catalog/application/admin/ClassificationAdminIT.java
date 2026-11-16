package com.mangateca.api.catalog.application.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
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

/** US1 Escenarios 1-7 y concurrencia: administración de clasificaciones con HTTP real y PostgreSQL. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class ClassificationAdminIT {

	private static final String ADMIN = "/api/v1/admin";

	private static final String NAME_IN_USE = "urn:mangateca:problem:classification-name-already-in-use";

	private static final String IN_USE = "urn:mangateca:problem:classification-in-use";

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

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
	@DisplayName("US1 Escenario 1 / FR-003: crear el género 'accion' con 'Acción' existente responde 409 sin eco del nombre")
	void shouldReturn409WhenCreatingGenreWithAccentInsensitiveDuplicate() {
		this.data.genre("Acción");

		EntityExchangeResult<String> result = send(HttpMethod.POST, ADMIN + "/genres", "{\"name\":\"accion\"}");

		assertThat(result.getStatus().value()).isEqualTo(409);
		JsonNode body = json(result);
		assertThat(body.path("type").asString()).isEqualTo(NAME_IN_USE);
		assertThat(result.getResponseBody()).doesNotContain("accion").doesNotContain("_uk");
	}

	@Test
	@DisplayName("US1 Escenario 2 / FR-003: renombrar 'Drama' a 'ACCIÓN' responde 409 y 'Drama' se conserva")
	void shouldReturn409AndKeepNameWhenRenamingToExistingName() {
		this.data.genre("Acción");
		UUID drama = this.data.genre("Drama");

		EntityExchangeResult<String> result = send(HttpMethod.PUT, ADMIN + "/genres/" + drama,
				"{\"name\":\"ACCIÓN\"}");

		assertThat(result.getStatus().value()).isEqualTo(409);
		assertThat(json(result).path("type").asString()).isEqualTo(NAME_IN_USE);
		EntityExchangeResult<String> detail = send(HttpMethod.GET, ADMIN + "/genres/" + drama, null);
		assertThat(detail.getStatus().value()).isEqualTo(200);
		assertThat(json(detail).path("name").asString()).isEqualTo("Drama");
	}

	@Test
	@DisplayName("US1 Escenario 3: dos autores con el mismo nombre se crean con ids distintos")
	void shouldCreateTwoAuthorsWithSameName() {
		EntityExchangeResult<String> first = send(HttpMethod.POST, ADMIN + "/authors", "{\"name\":\"Juan Pérez\"}");
		EntityExchangeResult<String> second = send(HttpMethod.POST, ADMIN + "/authors", "{\"name\":\"Juan Pérez\"}");

		assertThat(first.getStatus().value()).isEqualTo(201);
		assertThat(second.getStatus().value()).isEqualTo(201);
		assertThat(json(first).path("id").asString()).isNotEmpty().isNotEqualTo(json(second).path("id").asString());
	}

	@Test
	@DisplayName("FR-003 / FR-022 / Edge Cases: dos POST simultáneos de géneros con el mismo nombre normalizado dan un 201 y un 409")
	void shouldReturnOne201AndOne409WhenCreatingSameNormalizedGenreConcurrently() throws Exception {
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);
		List<Callable<EntityExchangeResult<String>>> tasks = new ArrayList<>();
		for (String name : List.of("Shōnen", " shonen ")) {
			tasks.add(() -> {
				ready.countDown();
				start.await();
				return send(HttpMethod.POST, ADMIN + "/genres", "{\"name\":\"" + name + "\"}");
			});
		}
		List<EntityExchangeResult<String>> results = new ArrayList<>();
		try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
			List<Future<EntityExchangeResult<String>>> futures = new ArrayList<>();
			for (Callable<EntityExchangeResult<String>> task : tasks) {
				futures.add(executor.submit(task));
			}
			ready.await();
			start.countDown();
			for (Future<EntityExchangeResult<String>> future : futures) {
				try {
					results.add(future.get());
				}
				catch (ExecutionException ex) {
					throw new AssertionError("la petición falló", ex);
				}
			}
		}

		List<Integer> statuses = results.stream().map(result -> result.getStatus().value()).sorted().toList();
		assertThat(statuses).containsExactly(201, 409);
		EntityExchangeResult<String> conflict = results.stream()
			.filter(result -> result.getStatus().value() == 409)
			.findFirst()
			.orElseThrow();
		assertThat(json(conflict).path("type").asString()).isEqualTo(NAME_IN_USE);
	}

	@Test
	@DisplayName("US1 Escenario 4 / FR-004: eliminar un género usado por un borrador responde 409 y el género sigue existiendo")
	void shouldReturn409WhenDeletingGenreUsedByDraftProduct() {
		UUID genre = this.data.genre("Acción");
		UUID publisher = this.data.publisher("Editorial Test");
		this.data.product("Borrador", publisher).status(PublicationStatus.DRAFT).genres(genre).insert();

		EntityExchangeResult<String> result = send(HttpMethod.DELETE, ADMIN + "/genres/" + genre, null);

		assertThat(result.getStatus().value()).isEqualTo(409);
		assertThat(json(result).path("type").asString()).isEqualTo(IN_USE);
		assertThat(send(HttpMethod.GET, ADMIN + "/genres/" + genre, null).getStatus().value()).isEqualTo(200);
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(value = PublicationStatus.class, names = { "PUBLISHED", "UNPUBLISHED" })
	@DisplayName("FR-004: eliminar un género usado por un producto publicado o no publicado responde 409 classification-in-use")
	void shouldReturn409WhenDeletingGenreUsedByNonDraftProduct(PublicationStatus status) {
		UUID genre = this.data.genre("Acción");
		UUID publisher = this.data.publisher("Editorial Test");
		this.data.product("Producto", publisher).status(status).genres(genre).insert();

		EntityExchangeResult<String> result = send(HttpMethod.DELETE, ADMIN + "/genres/" + genre, null);

		assertThat(result.getStatus().value()).isEqualTo(409);
		assertThat(json(result).path("type").asString()).isEqualTo(IN_USE);
		assertThat(send(HttpMethod.GET, ADMIN + "/genres/" + genre, null).getStatus().value()).isEqualTo(200);
	}

	@Test
	@DisplayName("FR-003: renombrar un género a su propio nombre cambiando solo mayúsculas y tildes responde 200, no 409")
	void shouldRenameGenreToOwnNameDifferingOnlyInCaseAndAccents() {
		UUID genre = this.data.genre("Acción");

		EntityExchangeResult<String> result = send(HttpMethod.PUT, ADMIN + "/genres/" + genre,
				"{\"name\":\"ACCION\"}");

		assertThat(result.getStatus().value()).isEqualTo(200);
		assertThat(json(result).path("name").asString()).isEqualTo("ACCION");
	}

	@Test
	@DisplayName("US1 Escenario 5 / FR-004: eliminar un género sin productos responde 204 y su GET admin pasa a 404")
	void shouldDeleteGenreWithoutProducts() {
		UUID genre = this.data.genre("Terror");

		assertThat(send(HttpMethod.DELETE, ADMIN + "/genres/" + genre, null).getStatus().value()).isEqualTo(204);
		assertThat(send(HttpMethod.GET, ADMIN + "/genres/" + genre, null).getStatus().value()).isEqualTo(404);
	}

	@Test
	@DisplayName("US1 Escenario 6 / FR-002: una serie con solo borradores es visible en admin y oculta en el catálogo público")
	void shouldShowSeriesWithOnlyDraftVolumesInAdminButNotInPublicCatalog() {
		UUID series = this.data.series("Dragon Ball", "Serie");
		UUID publisher = this.data.publisher("Editorial Test");
		this.data.product("Dragon Ball 1", publisher)
			.status(PublicationStatus.DRAFT)
			.series(series, 1)
			.insert();

		EntityExchangeResult<String> adminList = send(HttpMethod.GET, ADMIN + "/series", null);
		assertThat(adminList.getStatus().value()).isEqualTo(200);
		assertThat(json(adminList).path("content").toString()).contains(series.toString());
		assertThat(send(HttpMethod.GET, ADMIN + "/series/" + series, null).getStatus().value()).isEqualTo(200);

		EntityExchangeResult<String> publicList = send(HttpMethod.GET, "/api/v1/series", null, false);
		assertThat(publicList.getStatus().value()).isEqualTo(200);
		assertThat(publicList.getResponseBody()).doesNotContain(series.toString());
		assertThat(send(HttpMethod.GET, "/api/v1/series/" + series, null, false).getStatus().value()).isEqualTo(404);
	}

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = { "authors", "publishers", "genres", "series" })
	@DisplayName("US1 Escenario 7 / FR-002: el listado admin incluye clasificaciones sin productos o solo con no publicados, ordenado y paginado")
	void shouldListAllClassificationsOrderedByNameWithPageMetadata(String type) {
		UUID publisher = this.data.publisher("Editorial Base");
		UUID withUnpublished = insert(type, "Charlie");
		UUID withoutProducts = insert(type, "Alfa");
		insert(type, "Bravo");
		boolean duplicatedNames = "authors".equals(type); // solo los autores admiten nombres repetidos
		if (duplicatedNames) {
			insert(type, "Bravo");
		}
		link(type, withUnpublished, publisher);

		EntityExchangeResult<String> result = send(HttpMethod.GET, ADMIN + "/" + type, null);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode body = json(result);
		List<String> names = new ArrayList<>();
		List<String> ids = new ArrayList<>();
		for (JsonNode item : body.path("content")) {
			names.add(item.path("name").asString());
			ids.add(item.path("id").asString());
		}
		boolean isPublisher = "publishers".equals(type);
		// "publishers" incluye además la editorial base creada para los productos.
		List<String> expected = new ArrayList<>(List.of("Alfa", "Bravo", "Charlie"));
		if (duplicatedNames) {
			expected.add(2, "Bravo");
		}
		if (isPublisher) {
			expected.add("Editorial Base");
		}
		assertThat(names).containsExactlyElementsOf(expected);
		assertThat(ids).contains(withoutProducts.toString(), withUnpublished.toString());
		List<String> bravoIds = new ArrayList<>();
		for (JsonNode item : body.path("content")) {
			if ("Bravo".equals(item.path("name").asString())) {
				bravoIds.add(item.path("id").asString());
			}
		}
		assertThat(bravoIds).isSorted();
		assertThat(body.path("page").path("size").asInt()).isEqualTo(20);
		assertThat(body.path("page").path("number").asInt()).isZero();
		assertThat(body.path("page").path("totalElements").asLong()).isEqualTo(expected.size());
		assertThat(body.path("page").path("totalPages").asInt()).isEqualTo(1);
	}

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = { "authors", "publishers", "genres", "series" })
	@DisplayName("035 S3 (#14): /admin/{type} filtra por q (sin distinguir tildes ni mayúsculas) e incluye productCount")
	void shouldFilterByQueryAndIncludeProductCountInAdminClassifications(String type) {
		UUID publisher = this.data.publisher("Editorial Base");
		UUID matched = insert(type, "Clásico Épico");
		insert(type, "Otro Nombre");
		link(type, matched, publisher);

		EntityExchangeResult<String> result = send(HttpMethod.GET, ADMIN + "/" + type + "?q=epico", null);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode content = json(result).path("content");
		assertThat(content).hasSize(1);
		assertThat(content.path(0).path("id").asString()).isEqualTo(matched.toString());
		assertThat(content.path(0).path("productCount").asLong()).isEqualTo(1L);
		if ("series".equals(type)) {
			assertThat(content.path(0).path("type").asString()).isEqualTo("MANGA");
			assertThat(content.path(0).path("publisher").path("id").asString()).isEqualTo(publisher.toString());
			assertThat(content.path(0).path("volumeCount").asLong()).isZero();
		}
	}

	private UUID insert(String type, String name) {
		return switch (type) {
			case "authors" -> this.data.author(name);
			case "publishers" -> this.data.publisher(name);
			case "genres" -> this.data.genre(name);
			default -> this.data.series(name, "Descripción");
		};
	}

	/** Vincula la clasificación a un único producto UNPUBLISHED. */
	private void link(String type, UUID id, UUID basePublisher) {
		UUID publisher = "publishers".equals(type) ? id : basePublisher;
		CatalogTestData.ProductBuilder product = this.data.product("No publicado", publisher)
			.status(PublicationStatus.UNPUBLISHED);
		switch (type) {
			case "authors" -> product.authors(id);
			case "genres" -> product.genres(id);
			case "series" -> product.series(id, 1);
			default -> {
			}
		}
		product.insert();
	}

	private EntityExchangeResult<String> send(HttpMethod method, String uri, String body) {
		return send(method, uri, body, true);
	}

	private EntityExchangeResult<String> send(HttpMethod method, String uri, String body, boolean admin) {
		RestTestClient.RequestBodySpec request = this.client.method(method).uri(uri);
		if (admin) {
			request = request.header(HttpHeaders.AUTHORIZATION,
					"Bearer " + this.tokens.token("admin-1", List.of("ADMIN")));
		}
		if (body == null) {
			return request.exchange().returnResult(String.class);
		}
		return request.contentType(MediaType.APPLICATION_JSON).body(body).exchange().returnResult(String.class);
	}

	private static JsonNode json(EntityExchangeResult<String> result) {
		return MAPPER.readTree(result.getResponseBody());
	}

}
