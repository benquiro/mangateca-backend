package com.mangateca.api.catalog.application.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.support.JpaEntityInformationSupport;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.domain.Isbn;
import com.mangateca.api.catalog.Money;
import com.mangateca.api.catalog.domain.Product;
import com.mangateca.api.catalog.domain.ProductData;
import com.mangateca.api.catalog.domain.ProductType;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogFixtures;
import com.mangateca.api.catalog.support.CatalogTestData;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** US2 Escenarios 1, 3, 4 y 5: creacion de productos con HTTP real y PostgreSQL. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class ProductAdminIT {

	private static final String PRODUCTS = "/api/v1/admin/products";

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private EntityManager entityManager;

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
	@DisplayName("US2 Escenario 1 / FR-005 / FR-006: crear producto devuelve 201 DRAFT version 0 y no lo expone ni a el ni a sus clasificaciones en el catalogo publico")
	void shouldCreateDraftProductAndKeepItInvisibleInPublicCatalog() {
		UUID publisher = this.data.publisher("Editorial Nueva");
		UUID author = this.data.author("Autor Nuevo");
		UUID genre = this.data.genre("Genero Nuevo");
		UUID series = this.data.series("Serie Base", "Descripcion");
		this.data.product("Volumen publicado", this.data.publisher("Editorial Publicada"))
			.series(series, 1)
			.insert();

		EntityExchangeResult<String> result = post(body("Titulo Unico Borrador", publisher, author, genre,
				"978-4-08-882011-8", series, 2));

		assertThat(result.getStatus().value()).isEqualTo(201);
		JsonNode created = json(result);
		String id = created.path("id").asString();
		assertThat(id).isNotBlank();
		assertThat(created.path("version").asLong()).isZero();
		assertThat(created.path("status").asString()).isEqualTo("DRAFT");
		assertThat(created.path("firstPublishedAt").isNull() || created.path("firstPublishedAt").isMissingNode())
			.isTrue();

		assertThat(get("/api/v1/products").getResponseBody()).doesNotContain("Titulo Unico Borrador");
		assertThat(get("/api/v1/products?q=Titulo Unico Borrador").getResponseBody())
			.doesNotContain("Titulo Unico Borrador");
		assertThat(get("/api/v1/products/" + id).getStatus().value()).isEqualTo(404);
		EntityExchangeResult<String> volumes = get("/api/v1/series/" + series + "/volumes");
		assertThat(volumes.getStatus().value()).isEqualTo(200);
		assertThat(volumes.getResponseBody()).contains("Volumen publicado").doesNotContain("Titulo Unico Borrador");
		assertThat(get("/api/v1/authors").getResponseBody()).doesNotContain("Autor Nuevo");
		assertThat(get("/api/v1/genres").getResponseBody()).doesNotContain("Genero Nuevo");
		assertThat(get("/api/v1/publishers").getResponseBody()).doesNotContain("Editorial Nueva");
	}

	@Test
	@DisplayName("US2 Escenario 3 / FR-009: ISBN con guiones equivalente a uno existente responde 409 isbn-already-in-use")
	void shouldReturn409WhenIsbnAlreadyBelongsToAnotherProduct() {
		UUID publisher = this.data.publisher("Editorial");
		UUID author = this.data.author("Autor");
		UUID genre = this.data.genre("Genero");
		this.data.product("Existente", publisher).isbn("9784088820118").insert();

		EntityExchangeResult<String> result = post(body("Otro", publisher, author, genre, "978-4-08-882011-8",
				null, null));

		assertThat(result.getStatus().value()).isEqualTo(409);
		assertThat(json(result).path("type").asString()).isEqualTo("urn:mangateca:problem:isbn-already-in-use");
	}

	@Test
	@DisplayName("US2 Escenario 4 / FR-009: volumen repetido de una serie responde 409 volume-already-in-use")
	void shouldReturn409WhenVolumeAlreadyExistsInSeries() {
		UUID publisher = this.data.publisher("Editorial");
		UUID author = this.data.author("Autor");
		UUID genre = this.data.genre("Genero");
		UUID series = this.data.series("Serie", "Descripcion");
		this.data.product("Volumen 3", publisher).series(series, 3).insert();

		EntityExchangeResult<String> result = post(body("Otro volumen 3", publisher, author, genre, null, series, 3));

		assertThat(result.getStatus().value()).isEqualTo(409);
		assertThat(json(result).path("type").asString()).isEqualTo("urn:mangateca:problem:volume-already-in-use");
	}

	@Test
	@DisplayName("US2 Escenario 5 / FR-008 / FR-022: publisherId inexistente responde 400 con errors[field=publisherId]")
	void shouldReturn400WhenPublisherDoesNotExist() {
		UUID author = this.data.author("Autor");
		UUID genre = this.data.genre("Genero");

		EntityExchangeResult<String> result = post(body("Sin editorial", UUID.randomUUID(), author, genre, null,
				null, null));

		assertThat(result.getStatus().value()).isEqualTo(400);
		List<String> fields = new ArrayList<>();
		for (JsonNode error : json(result).path("errors")) {
			fields.add(error.path("field").asString());
		}
		assertThat(fields).contains("publisherId");
	}

	@Test
	@DisplayName("Riesgo persist/merge (plan, research R4): un Product recien creado es 'nuevo' para Spring Data, asi que save usa persist")
	void shouldTreatFreshlyCreatedProductAsNewEntity() {
		ProductData productData = new ProductData(ProductType.MANGA, "Titulo", "Sinopsis",
				Set.of(CatalogFixtures.author("Autor")), CatalogFixtures.publisher("Editorial"),
				Set.of(CatalogFixtures.genre("Genero")), new Isbn("9784088820118"), "es", 192,
				LocalDate.of(2024, 1, 15), Money.clp(9990), "https://covers.example/cover.jpg", null, null);
		Product product = Product.create(productData, Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"),
				ZoneOffset.UTC));

		boolean isNew = JpaEntityInformationSupport.getEntityInformation(Product.class, this.entityManager)
			.isNew(product);

		assertThat(isNew).isTrue();
	}

	@Test
	@DisplayName("US3 Escenario 2 / FR-010: PUT con price 12990 y version 0 responde 200 y el catalogo publico muestra 12990")
	void shouldShowNewPriceInPublicCatalogAfterReplace() {
		Fixture f = publishedFixture();

		EntityExchangeResult<String> result = put(f.id(), replaceBody(f, "Titulo", 12990, f.isbn(), null, null, 0));

		assertThat(result.getStatus().value()).isEqualTo(200);
		EntityExchangeResult<String> publicView = get("/api/v1/products/" + f.id());
		assertThat(publicView.getStatus().value()).isEqualTo(200);
		assertThat(publicView.getResponseBody()).contains("12990").doesNotContain("9990");
	}

	@Test
	@DisplayName("US3 Escenario 3 / FR-012 / FR-013: una edicion valida cambia la version y adelanta updatedAt")
	void shouldChangeVersionAndAdvanceUpdatedAtOnReplace() {
		Fixture f = publishedFixture();
		Instant previousUpdatedAt = this.jdbc.sql("SELECT updated_at FROM products WHERE id = :id")
			.param("id", f.id())
			.query(Timestamp.class)
			.single()
			.toInstant();

		EntityExchangeResult<String> result = put(f.id(), replaceBody(f, "Titulo editado", 12990, f.isbn(), null, null, 0));

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode updated = json(result);
		assertThat(updated.path("version").asLong()).isNotEqualTo(0L);
		assertThat(Instant.parse(updated.path("updatedAt").asString())).isAfter(previousUpdatedAt);
	}

	@Test
	@DisplayName("US3 Escenario 4 / FR-013: editar conservando el mismo ISBN y el mismo volumen de su serie responde 200")
	void shouldAcceptReplaceKeepingOwnIsbnAndSeriesVolume() {
		UUID publisher = this.data.publisher("Editorial");
		UUID author = this.data.author("Autor");
		UUID genre = this.data.genre("Genero");
		UUID series = this.data.series("Serie", "Descripcion");
		UUID id = this.data.product("Volumen 3", publisher)
			.isbn("9784088820118")
			.series(series, 3)
			.authors(author)
			.genres(genre)
			.insert();
		Fixture f = new Fixture(id, publisher, author, genre, "978-4-08-882011-8");

		EntityExchangeResult<String> result = put(id, replaceBody(f, "Volumen 3 editado", 9990, f.isbn(), series, 3, 0));

		assertThat(result.getStatus().value()).isEqualTo(200);
	}

	@Test
	@DisplayName("US4 Escenario 1 / FR-014: publicar un DRAFT responde 200 con firstPublishedAt y el producto aparece en el catalogo publico")
	void shouldPublishDraftAndExposeItInPublicCatalog() {
		UUID id = draftProduct("Borrador a publicar");

		EntityExchangeResult<String> result = changeStatus(id, "PUBLISHED", 0);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode published = json(result);
		assertThat(published.path("status").asString()).isEqualTo("PUBLISHED");
		assertThat(published.path("firstPublishedAt").isNull()).isFalse();
		assertThat(published.path("firstPublishedAt").isMissingNode()).isFalse();
		assertThat(get("/api/v1/products").getResponseBody()).contains("Borrador a publicar");
		assertThat(get("/api/v1/products/" + id).getStatus().value()).isEqualTo(200);
	}

	@ParameterizedTest(name = "{0} -> {1}")
	@CsvSource({ "PUBLISHED,DRAFT", "PUBLISHED,PUBLISHED", "UNPUBLISHED,DRAFT", "DRAFT,UNPUBLISHED" })
	@DisplayName("US4 Escenario 5 / FR-014 / FR-017: transicion prohibida responde 409 status-transition-not-allowed sin cambiar la BD")
	void shouldReturn409AndKeepStateWhenTransitionIsNotAllowed(PublicationStatus from, String target) {
		UUID publisher = this.data.publisher("Editorial");
		UUID id = this.data.product("Producto transicion", publisher).status(from).insert();

		EntityExchangeResult<String> result = changeStatus(id, target, 0);

		assertThat(result.getStatus().value()).isEqualTo(409);
		assertThat(json(result).path("type").asString())
			.isEqualTo("urn:mangateca:problem:status-transition-not-allowed");
		assertThat(storedState(id)).isEqualTo(from.name() + "/0");
	}

	@Test
	@DisplayName("US4 Escenario 6 / FR-011 / FR-017: publicar con version obsoleta responde 409 stale-version y sigue DRAFT")
	void shouldReturn409StaleVersionWhenPublishingWithOutdatedVersion() {
		UUID publisher = this.data.publisher("Editorial");
		UUID author = this.data.author("Autor");
		UUID genre = this.data.genre("Genero");
		UUID id = this.data.product("Borrador", publisher)
			.status(PublicationStatus.DRAFT)
			.authors(author)
			.genres(genre)
			.insert();
		Fixture f = new Fixture(id, publisher, author, genre, null);
		assertThat(put(id, replaceBody(f, "Borrador editado", 9990, null, null, null, 0)).getStatus().value())
			.isEqualTo(200);

		EntityExchangeResult<String> result = changeStatus(id, "PUBLISHED", 0);

		assertThat(result.getStatus().value()).isEqualTo(409);
		assertThat(json(result).path("type").asString()).isEqualTo("urn:mangateca:problem:stale-version");
		assertThat(storedState(id)).startsWith("DRAFT/");
	}

	@Test
	@DisplayName("US5 Escenario 1 / FR-018 / FR-019: el listado admin sin filtros devuelve los tres estados con status, version y page.*")
	void shouldListAllStatusesWithStatusAndVersion() {
		UUID publisher = this.data.publisher("Editorial");
		this.data.product("Borrador", publisher).status(PublicationStatus.DRAFT).insert();
		this.data.product("Publicado", publisher).status(PublicationStatus.PUBLISHED).insert();
		this.data.product("Despublicado", publisher).status(PublicationStatus.UNPUBLISHED).insert();

		EntityExchangeResult<String> result = adminGet(PRODUCTS);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode body = json(result);
		assertThat(body.path("page").path("totalElements").asLong()).isEqualTo(3);
		assertThat(body.path("page").path("number").asInt()).isZero();
		assertThat(body.path("page").path("size").asInt()).isEqualTo(20);
		assertThat(body.path("page").path("totalPages").asInt()).isEqualTo(1);
		assertThat(body.path("content")).hasSize(3);
		List<String> statuses = new ArrayList<>();
		for (JsonNode item : body.path("content")) {
			statuses.add(item.path("status").asString());
			assertThat(item.path("version").isNumber()).isTrue();
		}
		assertThat(statuses).containsExactlyInAnyOrder("DRAFT", "PUBLISHED", "UNPUBLISHED");
	}

	@Test
	@DisplayName("US5 Escenario 2 / FR-018: ?status=DRAFT devuelve solo borradores")
	void shouldListOnlyDraftsWhenStatusFilterIsDraft() {
		UUID publisher = this.data.publisher("Editorial");
		this.data.product("Borrador uno", publisher).status(PublicationStatus.DRAFT).insert();
		this.data.product("Borrador dos", publisher).status(PublicationStatus.DRAFT).insert();
		this.data.product("Publicado", publisher).status(PublicationStatus.PUBLISHED).insert();
		this.data.product("Despublicado", publisher).status(PublicationStatus.UNPUBLISHED).insert();

		EntityExchangeResult<String> result = adminGet(PRODUCTS + "?status=DRAFT");

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode body = json(result);
		assertThat(body.path("page").path("totalElements").asLong()).isEqualTo(2);
		assertThat(body.path("content")).hasSize(2);
		for (JsonNode item : body.path("content")) {
			assertThat(item.path("status").asString()).isEqualTo("DRAFT");
		}
	}

	@ParameterizedTest(name = "sort={0}")
	@CsvSource({ "'createdAt,asc',Antiguo|Medio|Reciente", "'createdAt,desc',Reciente|Medio|Antiguo" })
	@DisplayName("US5 Escenario 3 / FR-018: ?sort=createdAt ordena por fecha de creacion, no por primera publicacion")
	void shouldSortAdminListingByCreationDate(String sort, String expectedOrder) {
		UUID publisher = this.data.publisher("Editorial");
		UUID oldest = this.data.product("Antiguo", publisher)
			.status(PublicationStatus.PUBLISHED)
			.createdAt(Instant.parse("2025-01-01T00:00:00Z"))
			.insert();
		UUID middle = this.data.product("Medio", publisher)
			.status(PublicationStatus.PUBLISHED)
			.createdAt(Instant.parse("2025-02-01T00:00:00Z"))
			.insert();
		this.data.product("Reciente", publisher)
			.status(PublicationStatus.DRAFT)
			.createdAt(Instant.parse("2025-03-01T00:00:00Z"))
			.insert();
		setFirstPublishedAt(oldest, "2025-06-01T00:00:00Z");
		setFirstPublishedAt(middle, "2025-04-01T00:00:00Z");

		EntityExchangeResult<String> result = adminGet(PRODUCTS + "?sort=" + sort);

		assertThat(result.getStatus().value()).isEqualTo(200);
		List<String> titles = new ArrayList<>();
		for (JsonNode item : json(result).path("content")) {
			titles.add(item.path("title").asString());
		}
		assertThat(titles).containsExactly(expectedOrder.split("\\|"));
	}

	@Test
	@DisplayName("US5 Escenario 4 / FR-019: detalle admin de un DRAFT nunca publicado devuelve 200 con firstPublishedAt null")
	void shouldReturnDraftDetailWithNullFirstPublishedAt() {
		UUID publisher = this.data.publisher("Editorial");
		UUID author = this.data.author("Autor");
		UUID genre = this.data.genre("Genero");
		UUID id = this.data.product("Borrador detalle", publisher)
			.status(PublicationStatus.DRAFT)
			.price(8990)
			.authors(author)
			.genres(genre)
			.insert();

		EntityExchangeResult<String> result = adminGet(PRODUCTS + "/" + id);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode detail = json(result);
		assertThat(detail.path("id").asString()).isEqualTo(id.toString());
		assertThat(detail.path("title").asString()).isEqualTo("Borrador detalle");
		assertThat(detail.path("price").asLong()).isEqualTo(8990);
		assertThat(detail.path("status").asString()).isEqualTo("DRAFT");
		assertThat(detail.path("version").asLong()).isZero();
		assertThat(detail.path("createdAt").asString()).isNotBlank();
		assertThat(detail.path("updatedAt").asString()).isNotBlank();
		assertThat(detail.path("firstPublishedAt").isNull()).isTrue();
	}

	@Test
	@DisplayName("US5 / FR-018: ?status con valor invalido responde 400 ProblemDetail")
	void shouldReturn400WhenStatusFilterIsInvalid() {
		EntityExchangeResult<String> result = adminGet(PRODUCTS + "?status=XXX");

		assertThat(result.getStatus().value()).isEqualTo(400);
		assertThat(json(result).path("status").asInt()).isEqualTo(400);
		assertThat(json(result).path("title").asString()).isNotBlank();
	}

	@Test
	@DisplayName("031 FR-010 / US2: admin encuentra por sinopsis y serie incluidos no publicados, manteniendo orden por defecto createdAt,desc")
	void shouldSearchSynopsisAndSeriesInAdminKeepingDefaultCreatedAtDescOrder() {
		UUID publisher = this.data.publisher("Editorial");
		UUID serie = this.data.series("Dragon Ball", "Serie");
		this.data.product("Antiguo en sinopsis", publisher)
			.synopsis("Aventura de piratas en alta mar")
			.status(PublicationStatus.PUBLISHED)
			.createdAt(Instant.parse("2025-01-01T00:00:00Z"))
			.insert();
		this.data.product("Reciente en borrador", publisher)
			.synopsis("Otro libro de piratas")
			.status(PublicationStatus.DRAFT)
			.createdAt(Instant.parse("2025-03-01T00:00:00Z"))
			.insert();
		this.data.product("Volumen despublicado", publisher)
			.series(serie, 1)
			.status(PublicationStatus.UNPUBLISHED)
			.createdAt(Instant.parse("2025-02-01T00:00:00Z"))
			.insert();

		EntityExchangeResult<String> synopsisResult = adminGet(PRODUCTS + "?q=piratas");
		assertThat(synopsisResult.getStatus().value()).isEqualTo(200);
		List<String> synopsisTitles = new ArrayList<>();
		for (JsonNode item : json(synopsisResult).path("content")) {
			synopsisTitles.add(item.path("title").asString());
		}
		assertThat(synopsisTitles).containsExactly("Reciente en borrador", "Antiguo en sinopsis");

		EntityExchangeResult<String> seriesResult = adminGet(PRODUCTS + "?q=dragon");
		assertThat(seriesResult.getStatus().value()).isEqualTo(200);
		List<String> seriesTitles = new ArrayList<>();
		for (JsonNode item : json(seriesResult).path("content")) {
			seriesTitles.add(item.path("title").asString());
		}
		assertThat(seriesTitles).containsExactly("Volumen despublicado");
	}

	@Test
	@DisplayName("031 FR-010: admin no aplica tolerancia a errores de escritura (berserc devuelve vacío aunque exista Berserk)")
	void shouldNotApplyTypoToleranceInAdminListing() {
		UUID publisher = this.data.publisher("Editorial");
		this.data.product("Berserk, Vol. 1", publisher).insert();

		EntityExchangeResult<String> result = adminGet(PRODUCTS + "?q=berserc");

		assertThat(result.getStatus().value()).isEqualTo(200);
		assertThat(json(result).path("content")).isEmpty();
		assertThat(json(result).path("page").path("totalElements").asLong()).isZero();
	}

	@Test
	@DisplayName("US5 / FR-019: detalle admin de un UUID inexistente responde 404")
	void shouldReturn404WhenAdminProductDoesNotExist() {
		EntityExchangeResult<String> result = adminGet(PRODUCTS + "/" + UUID.randomUUID());

		assertThat(result.getStatus().value()).isEqualTo(404);
		assertThat(json(result).path("status").asInt()).isEqualTo(404);
	}

	@Test
	@DisplayName("US6 Escenario 1 / FR-020: eliminar un DRAFT responde 204, el detalle admin da 404 y autor, genero y editorial siguen existiendo")
	void shouldDeleteDraftAndKeepClassifications() {
		UUID publisher = this.data.publisher("Editorial");
		UUID author = this.data.author("Autor");
		UUID genre = this.data.genre("Genero");
		UUID id = this.data.product("Borrador a eliminar", publisher)
			.status(PublicationStatus.DRAFT)
			.authors(author)
			.genres(genre)
			.insert();

		EntityExchangeResult<String> result = delete(id, 0);

		assertThat(result.getStatus().value()).isEqualTo(204);
		assertThat(adminGet(PRODUCTS + "/" + id).getStatus().value()).isEqualTo(404);
		assertThat(adminGet("/api/v1/admin/authors/" + author).getStatus().value()).isEqualTo(200);
		assertThat(adminGet("/api/v1/admin/genres/" + genre).getStatus().value()).isEqualTo(200);
		assertThat(adminGet("/api/v1/admin/publishers/" + publisher).getStatus().value()).isEqualTo(200);
	}

	@Test
	@DisplayName("US6 Escenario 2 / FR-011 / FR-020: eliminar con version obsoleta responde 409 stale-version y el borrador conserva los cambios")
	void shouldReturn409StaleVersionWhenDeletingWithOutdatedVersion() {
		UUID publisher = this.data.publisher("Editorial");
		UUID author = this.data.author("Autor");
		UUID genre = this.data.genre("Genero");
		UUID id = this.data.product("Borrador", publisher)
			.status(PublicationStatus.DRAFT)
			.authors(author)
			.genres(genre)
			.insert();
		long readVersion = json(adminGet(PRODUCTS + "/" + id)).path("version").asLong();
		Fixture f = new Fixture(id, publisher, author, genre, null);
		assertThat(put(id, replaceBody(f, "Borrador editado", 9990, null, null, null, readVersion)).getStatus().value())
			.isEqualTo(200);

		EntityExchangeResult<String> result = delete(id, readVersion);

		assertThat(result.getStatus().value()).isEqualTo(409);
		assertThat(json(result).path("type").asString()).isEqualTo("urn:mangateca:problem:stale-version");
		EntityExchangeResult<String> detail = adminGet(PRODUCTS + "/" + id);
		assertThat(detail.getStatus().value()).isEqualTo(200);
		assertThat(json(detail).path("title").asString()).isEqualTo("Borrador editado");
	}

	@ParameterizedTest(name = "{0}")
	@CsvSource({ "PUBLISHED", "UNPUBLISHED" })
	@DisplayName("US6 Escenario 3 / FR-020: eliminar un producto no DRAFT responde 409 product-not-deletable y el producto sigue existiendo")
	void shouldReturn409WhenDeletingNonDraftProduct(PublicationStatus status) {
		UUID publisher = this.data.publisher("Editorial");
		UUID id = this.data.product("Producto no borrable", publisher).status(status).insert();

		EntityExchangeResult<String> result = delete(id, 0);

		assertThat(result.getStatus().value()).isEqualTo(409);
		assertThat(json(result).path("type").asString()).isEqualTo("urn:mangateca:problem:product-not-deletable");
		assertThat(storedState(id)).isEqualTo(status.name() + "/0");
	}

	@Test
	@DisplayName("US6 / FR-020: eliminar sin ?version= responde 400 con errors[field=version] y el borrador sigue existiendo")
	void shouldReturn400WhenDeletingWithoutVersionParam() {
		UUID publisher = this.data.publisher("Editorial");
		UUID id = this.data.product("Borrador sin version", publisher).status(PublicationStatus.DRAFT).insert();

		EntityExchangeResult<String> result = this.client.method(HttpMethod.DELETE)
			.uri(PRODUCTS + "/" + id)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + this.tokens.token("00000000-0000-0000-0000-0000000000a1", List.of("ADMIN"), "admin@example.com"))
			.exchange()
			.returnResult(String.class);

		assertThat(result.getStatus().value()).isEqualTo(400);
		List<String> fields = new ArrayList<>();
		for (JsonNode error : json(result).path("errors")) {
			fields.add(error.path("field").asString());
		}
		assertThat(fields).contains("version");
		assertThat(adminGet(PRODUCTS + "/" + id).getStatus().value()).isEqualTo(200);
	}

	@Test
	@DisplayName("US6 / FR-020: eliminar un id inexistente con version responde 404")
	void shouldReturn404WhenDeletingNonExistentProduct() {
		EntityExchangeResult<String> result = delete(UUID.randomUUID(), 0);

		assertThat(result.getStatus().value()).isEqualTo(404);
		assertThat(json(result).path("status").asInt()).isEqualTo(404);
	}

	private EntityExchangeResult<String> delete(UUID id, long version) {
		return this.client.method(HttpMethod.DELETE)
			.uri(PRODUCTS + "/" + id + "?version=" + version)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + this.tokens.token("00000000-0000-0000-0000-0000000000a1", List.of("ADMIN"), "admin@example.com"))
			.exchange()
			.returnResult(String.class);
	}

	private void setFirstPublishedAt(UUID id, String instant) {
		this.jdbc.sql("UPDATE products SET first_published_at = :at WHERE id = :id")
			.param("at", Timestamp.from(Instant.parse(instant)))
			.param("id", id)
			.update();
	}

	private EntityExchangeResult<String> adminGet(String uri) {
		return this.client.get()
			.uri(uri)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + this.tokens.token("00000000-0000-0000-0000-0000000000a1", List.of("ADMIN"), "admin@example.com"))
			.exchange()
			.returnResult(String.class);
	}

	private UUID draftProduct(String title) {
		UUID publisher = this.data.publisher("Editorial " + title);
		return this.data.product(title, publisher).status(PublicationStatus.DRAFT).insert();
	}

	private String storedState(UUID id) {
		return this.jdbc.sql("SELECT status || '/' || version FROM products WHERE id = :id")
			.param("id", id)
			.query(String.class)
			.single();
	}

	private EntityExchangeResult<String> changeStatus(UUID id, String status, long version) {
		return this.client.method(HttpMethod.PUT)
			.uri(PRODUCTS + "/" + id + "/status")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + this.tokens.token("00000000-0000-0000-0000-0000000000a1", List.of("ADMIN"), "admin@example.com"))
			.contentType(MediaType.APPLICATION_JSON)
			.body("{\"status\":\"" + status + "\",\"version\":" + version + "}")
			.exchange()
			.returnResult(String.class);
	}

	private record Fixture(UUID id, UUID publisher, UUID author, UUID genre, String isbn) {
	}

	private Fixture publishedFixture() {
		UUID publisher = this.data.publisher("Editorial");
		UUID author = this.data.author("Autor");
		UUID genre = this.data.genre("Genero");
		UUID id = this.data.product("Original", publisher).price(9990).authors(author).genres(genre).insert();
		return new Fixture(id, publisher, author, genre, null);
	}

	private static String replaceBody(Fixture f, String title, long price, String isbn, UUID series, Integer volume,
			long version) {
		String base = body(title, f.publisher(), f.author(), f.genre(), isbn, series, volume);
		return base.replace("\"price\":9990", "\"price\":" + price).replaceAll("}$", ",\"version\":" + version + "}");
	}

	private EntityExchangeResult<String> put(UUID id, String body) {
		return this.client.method(HttpMethod.PUT)
			.uri(PRODUCTS + "/" + id)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + this.tokens.token("00000000-0000-0000-0000-0000000000a1", List.of("ADMIN"), "admin@example.com"))
			.contentType(MediaType.APPLICATION_JSON)
			.body(body)
			.exchange()
			.returnResult(String.class);
	}

	private static String body(String title, UUID publisher, UUID author, UUID genre, String isbn, UUID series,
			Integer volume) {
		StringBuilder json = new StringBuilder("{\"type\":\"MANGA\",\"title\":\"").append(title)
			.append("\",\"synopsis\":\"Sinopsis\",\"authorIds\":[\"")
			.append(author)
			.append("\"],\"publisherId\":\"")
			.append(publisher)
			.append("\",\"genreIds\":[\"")
			.append(genre)
			.append("\"],\"language\":\"es\",\"pageCount\":192,\"publicationDate\":\"2024-01-15\",\"price\":9990,")
			.append("\"coverUrl\":\"https://covers.example/cover.jpg\"");
		if (isbn != null) {
			json.append(",\"isbn\":\"").append(isbn).append('"');
		}
		if (series != null) {
			json.append(",\"seriesId\":\"").append(series).append("\",\"volumeNumber\":").append(volume);
		}
		return json.append('}').toString();
	}

	private EntityExchangeResult<String> post(String body) {
		return this.client.method(HttpMethod.POST)
			.uri(PRODUCTS)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + this.tokens.token("00000000-0000-0000-0000-0000000000a1", List.of("ADMIN"), "admin@example.com"))
			.contentType(MediaType.APPLICATION_JSON)
			.body(body)
			.exchange()
			.returnResult(String.class);
	}

	private EntityExchangeResult<String> get(String uri) {
		return this.client.get().uri(uri).exchange().returnResult(String.class);
	}

	@Test
	@DisplayName("035 S3 (#7, #8): GET /admin/products expone stockQuantity, publisher y offer y ordena por stock y status; el detalle incluye images y offer también en DRAFT")
	void shouldExposeStockPublisherOfferAndImagesInAdminProductsAndSupportStockAndStatusSort() {
		UUID pubA = this.data.publisher("Editorial Alfa");
		UUID pubB = this.data.publisher("Editorial Beta");
		UUID author = this.data.author("Autor Test");
		UUID genre = this.data.genre("Género Test");
		UUID pDraft = this.data.product("Borrador con Oferta", pubA)
			.status(PublicationStatus.DRAFT)
			.authors(author)
			.genres(genre)
			.price(10000)
			.insert();
		UUID pPublished = this.data.product("Publicado con Stock", pubB)
			.status(PublicationStatus.PUBLISHED)
			.authors(author)
			.genres(genre)
			.price(12000)
			.insert();
		this.jdbc.sql("""
				INSERT INTO product_metrics (product_id, in_stock, stock_quantity)
				VALUES (:p1, false, 2), (:p2, true, 15)
				ON CONFLICT (product_id) DO UPDATE SET in_stock = EXCLUDED.in_stock, stock_quantity = EXCLUDED.stock_quantity
				""").param("p1", pDraft).param("p2", pPublished).update();
		Instant now = Instant.now();
		this.jdbc.sql("""
				INSERT INTO product_offers (id, product_id, sale_price, previous_price, starts_at, ends_at, created_at, updated_at)
				VALUES (:id, :productId, 7500, 10000, :starts, :ends, :now, :now)
				""")
			.param("id", UUID.randomUUID())
			.param("productId", pDraft)
			.param("starts", Timestamp.from(now.minusSeconds(60)))
			.param("ends", Timestamp.from(now.plusSeconds(3600)))
			.param("now", Timestamp.from(now))
			.update();
		this.jdbc.sql("""
				INSERT INTO product_images (product_id, position, url, alt_text)
				VALUES (:productId, 0, 'https://images.example/gal-1.jpg', 'Vista interior')
				""").param("productId", pDraft).update();

		EntityExchangeResult<String> byStockDesc = this.client.get()
			.uri(PRODUCTS + "?sort=stock,desc")
			.header(HttpHeaders.AUTHORIZATION,
					"Bearer " + this.tokens.token("00000000-0000-0000-0000-0000000000a1", List.of("ADMIN"), "admin@example.com"))
			.exchange()
			.returnResult(String.class);
		assertThat(byStockDesc.getStatus().value()).isEqualTo(200);
		JsonNode content = json(byStockDesc).path("content");
		assertThat(content).hasSize(2);
		assertThat(content.path(0).path("id").asString()).isEqualTo(pPublished.toString());
		assertThat(content.path(0).path("stockQuantity").asInt()).isEqualTo(15);
		assertThat(content.path(0).path("publisher").path("name").asString()).isEqualTo("Editorial Beta");
		assertThat(content.path(1).path("id").asString()).isEqualTo(pDraft.toString());
		assertThat(content.path(1).path("stockQuantity").asInt()).isEqualTo(2);
		assertThat(content.path(1).path("offer").path("salePrice").asLong()).isEqualTo(7500L);

		EntityExchangeResult<String> byStatusAsc = this.client.get()
			.uri(PRODUCTS + "?sort=status,asc")
			.header(HttpHeaders.AUTHORIZATION,
					"Bearer " + this.tokens.token("00000000-0000-0000-0000-0000000000a1", List.of("ADMIN"), "admin@example.com"))
			.exchange()
			.returnResult(String.class);
		assertThat(byStatusAsc.getStatus().value()).isEqualTo(200);
		assertThat(json(byStatusAsc).path("content").path(0).path("status").asString()).isEqualTo("DRAFT");

		EntityExchangeResult<String> detail = this.client.get()
			.uri(PRODUCTS + "/" + pDraft)
			.header(HttpHeaders.AUTHORIZATION,
					"Bearer " + this.tokens.token("00000000-0000-0000-0000-0000000000a1", List.of("ADMIN"), "admin@example.com"))
			.exchange()
			.returnResult(String.class);
		assertThat(detail.getStatus().value()).isEqualTo(200);
		JsonNode detailBody = json(detail);
		assertThat(detailBody.path("offer").path("salePrice").asLong()).isEqualTo(7500L);
		assertThat(detailBody.path("images")).hasSize(1);
		assertThat(detailBody.path("images").path(0).path("url").asString())
			.isEqualTo("https://images.example/gal-1.jpg");
	}

	private static JsonNode json(EntityExchangeResult<String> result) {
		return MAPPER.readTree(result.getResponseBody());
	}

}
