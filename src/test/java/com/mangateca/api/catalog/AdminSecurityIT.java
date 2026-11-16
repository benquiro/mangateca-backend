package com.mangateca.api.catalog;

import static com.mangateca.api.ProblemDetailsAssertions.assertProblemDetails;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.application.admin.ClassificationAdminService;
import com.mangateca.api.catalog.application.admin.ProductAdminService;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * FR-021 / SC-005 / US7 Escenarios 1 y 2: todo el espacio {@code /api/v1/admin/**} exige rol
 * ADMIN; la autorizacion se resuelve antes que la validacion del cuerpo.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class AdminSecurityIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final String ID = UUID.fromString("00000000-0000-0000-0000-000000000001").toString();

	private static final String PRODUCT_BODY = """
			{"title":"Dragon Ball 1","isbn":"9781569319208","price":9.99,"publisherId":"%s","version":0}
			""".formatted(ID);

	private static final String STATUS_BODY = "{\"status\":\"PUBLISHED\",\"version\":0}";

	private static final String NAMED_BODY = "{\"name\":\"Nombre\"}";

	private static final String SERIES_BODY = "{\"name\":\"Serie\",\"description\":\"Descripcion\"}";

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private ProductAdminService productAdminService;

	@Autowired
	private ClassificationAdminService classificationAdminService;

	private CatalogTestData data;

	@ParameterizedTest(name = "{0}")
	@MethodSource("operations")
	@DisplayName("FR-021 / US7 escenario 1: sin token responde 401 Problem Details")
	void shouldReturn401ProblemDetailsWithoutToken(Operation op) {
		EntityExchangeResult<String> result = exchange(op.method(), op.validUri(), op.validBody(), null);

		assertThat(result.getStatus().value()).as(op.toString()).isEqualTo(401);
		assertProblemDetails(result, 401, op.validPath());
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("operations")
	@DisplayName("FR-021 / SC-005 / US7 escenario 2: CUSTOMER con cuerpo valido responde 403 Problem Details")
	void shouldReturn403ProblemDetailsForCustomerWithValidBody(Operation op) {
		EntityExchangeResult<String> result = exchange(op.method(), op.validUri(), op.validBody(), customerToken());

		assertThat(result.getStatus().value()).as(op.toString()).isEqualTo(403);
		assertProblemDetails(result, 403, op.validPath());
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("operations")
	@DisplayName("FR-021 / SC-005 / US7 escenario 2: CUSTOMER con cuerpo invalido responde 403, nunca 400")
	void shouldReturn403NeverBadRequestForCustomerWithInvalidBody(Operation op) {
		EntityExchangeResult<String> result = exchange(op.method(), op.invalidUri(), op.invalidBody(),
				customerToken());

		assertThat(result.getStatus().value()).as(op.toString()).isEqualTo(403);
		assertThat(result.getResponseHeaders().getContentType()).as(op.toString())
			.isNotNull()
			.matches(type -> type.isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("adminOperations")
	@DisplayName("FR-021 / SC-005 / US7 escenarios 1 y 2: ADMIN recibe la respuesta de exito de cada operacion")
	void shouldReturnSuccessResponseForAdmin(AdminCase op) {
		Seed seed = seed();
		String admin = this.tokens.token("00000000-0000-0000-0000-0000000000a1", List.of("ADMIN"), "admin@example.com");

		EntityExchangeResult<String> result = exchange(op.method(), op.uri().apply(seed), op.body().apply(seed),
				admin);

		assertThat(result.getStatus().value()).as(op.label()).isEqualTo(op.status());
		if (op.shape() == Shape.NONE) {
			return;
		}
		JsonNode json = MAPPER.readTree(result.getResponseBody());
		boolean sentName = op.method() != HttpMethod.GET;
		switch (op.shape()) {
			case NAMED -> {
				assertThat(json.hasNonNull("id")).as(op.label()).isTrue();
				assertThat(json.hasNonNull("name")).as(op.label()).isTrue();
				if (sentName) {
					assertThat(json.path("name").asString()).as(op.label()).isEqualTo("Nombre");
				}
			}
			case SERIES -> {
				assertThat(json.hasNonNull("id")).as(op.label()).isTrue();
				assertThat(json.hasNonNull("name")).as(op.label()).isTrue();
				assertThat(json.hasNonNull("description")).as(op.label()).isTrue();
				if (sentName) {
					assertThat(json.path("name").asString()).as(op.label()).isEqualTo("Serie");
					assertThat(json.path("description").asString()).as(op.label()).isEqualTo("Descripcion");
				}
			}
			case PRODUCT -> {
				assertThat(json.hasNonNull("id")).as(op.label()).isTrue();
				assertThat(json.hasNonNull("status")).as(op.label()).isTrue();
				assertThat(json.hasNonNull("version")).as(op.label()).isTrue();
			}
			case PAGE -> {
				assertThat(json.has("content")).as(op.label()).isTrue();
				assertThat(json.has("page")).as(op.label()).isTrue();
			}
			default -> throw new IllegalStateException(op.label());
		}
	}

	@Test
	@DisplayName("FR-021 / SC-005: CUSTOMER invocando ProductAdminService directamente recibe AccessDeniedException")
	void shouldDenyCustomerOnProductAdminServiceMethod() {
		SecurityContextHolder.getContext()
			.setAuthentication(new TestingAuthenticationToken("customer-1", "n/a", "ROLE_CUSTOMER"));

		assertThatThrownBy(() -> this.productAdminService.get(UUID.randomUUID()))
			.isInstanceOf(AccessDeniedException.class);
	}

	@Test
	@DisplayName("FR-021 / SC-005: CUSTOMER invocando ClassificationAdminService directamente recibe AccessDeniedException")
	void shouldDenyCustomerOnClassificationAdminServiceMethod() {
		SecurityContextHolder.getContext()
			.setAuthentication(new TestingAuthenticationToken("customer-1", "n/a", "ROLE_CUSTOMER"));

		assertThatThrownBy(() -> this.classificationAdminService.getAuthor(UUID.randomUUID()))
			.isInstanceOf(AccessDeniedException.class);
	}

	@BeforeEach
	void cleanCatalog() {
		this.data = new CatalogTestData(this.jdbc);
		this.data.clear();
	}

	@AfterEach
	void cleanUp() {
		SecurityContextHolder.clearContext();
		this.data.clear();
	}

	private Seed seed() {
		UUID publisher = this.data.publisher("Editorial Usada");
		UUID author = this.data.author("Autor Usado");
		UUID genre = this.data.genre("Genero Usado");
		UUID product = this.data.product("Producto Borrador", publisher)
			.status(PublicationStatus.DRAFT)
			.authors(author)
			.genres(genre)
			.insert();
		return new Seed(publisher, author, genre, product, this.data.publisher("Editorial Libre"),
				this.data.author("Autor Libre"), this.data.genre("Genero Libre"),
				this.data.series("Serie Libre", "Descripcion"));
	}

	private static String productBody(Seed seed) {
		return """
				{"title":"Dragon Ball 1","type":"MANGA","synopsis":"Sinopsis","authorIds":["%s"],"publisherId":"%s",\
				"genreIds":["%s"],"language":"es","pageCount":192,"publicationDate":"2024-01-15","price":9990,\
				"coverUrl":"https://covers.example/cover.jpg","version":0}
				""".formatted(seed.author(), seed.publisher(), seed.genre());
	}

	static Stream<AdminCase> adminOperations() {
		List<AdminCase> cases = new ArrayList<>();
		String products = "/api/v1/admin/products";
		cases.add(new AdminCase("GET products", HttpMethod.GET, s -> products, s -> null, 200, Shape.PAGE));
		cases.add(new AdminCase("POST products", HttpMethod.POST, s -> products, AdminSecurityIT::productBody, 201,
				Shape.PRODUCT));
		cases.add(new AdminCase("GET products/{id}", HttpMethod.GET, s -> products + "/" + s.product(), s -> null,
				200, Shape.PRODUCT));
		cases.add(new AdminCase("PUT products/{id}", HttpMethod.PUT, s -> products + "/" + s.product(),
				AdminSecurityIT::productBody, 200, Shape.PRODUCT));
		cases.add(new AdminCase("DELETE products/{id}", HttpMethod.DELETE,
				s -> products + "/" + s.product() + "?version=0", s -> null, 204, Shape.NONE));
		cases.add(new AdminCase("PUT products/{id}/status", HttpMethod.PUT,
				s -> products + "/" + s.product() + "/status", s -> STATUS_BODY, 200, Shape.PRODUCT));
		for (String type : List.of("authors", "publishers", "genres", "series")) {
			boolean series = "series".equals(type);
			String body = series ? SERIES_BODY : NAMED_BODY;
			Shape shape = series ? Shape.SERIES : Shape.NAMED;
			String collection = "/api/v1/admin/" + type;
			Function<Seed, String> free = s -> collection + "/" + s.freeId(type);
			cases.add(new AdminCase("GET " + type, HttpMethod.GET, s -> collection, s -> null, 200, Shape.PAGE));
			cases.add(new AdminCase("POST " + type, HttpMethod.POST, s -> collection, s -> body, 201, shape));
			cases.add(new AdminCase("GET " + type + "/{id}", HttpMethod.GET, free, s -> null, 200, shape));
			cases.add(new AdminCase("PUT " + type + "/{id}", HttpMethod.PUT, free, s -> body, 200, shape));
			cases.add(new AdminCase("DELETE " + type + "/{id}", HttpMethod.DELETE, free, s -> null, 204,
					Shape.NONE));
		}
		return cases.stream();
	}

	enum Shape {
		NONE, NAMED, SERIES, PRODUCT, PAGE
	}

	record Seed(UUID publisher, UUID author, UUID genre, UUID product, UUID freePublisher, UUID freeAuthor,
			UUID freeGenre, UUID freeSeries) {

		UUID freeId(String type) {
			return switch (type) {
				case "authors" -> this.freeAuthor;
				case "publishers" -> this.freePublisher;
				case "genres" -> this.freeGenre;
				default -> this.freeSeries;
			};
		}

	}

	record AdminCase(String label, HttpMethod method, Function<Seed, String> uri, Function<Seed, String> body,
			int status, Shape shape) {

		@Override
		public String toString() {
			return this.label;
		}

	}

	static Stream<Operation> operations() {
		List<Operation> ops = new ArrayList<>();
		String products = "/api/v1/admin/products";
		String product = products + "/" + ID;
		ops.add(new Operation(HttpMethod.GET, products, null, null));
		ops.add(new Operation(HttpMethod.POST, products, PRODUCT_BODY, "{}"));
		ops.add(new Operation(HttpMethod.GET, product, null, null));
		ops.add(new Operation(HttpMethod.PUT, product, PRODUCT_BODY, "{}"));
		ops.add(new Operation(HttpMethod.DELETE, product + "?version=0", null, product, null));
		ops.add(new Operation(HttpMethod.PUT, product + "/status", STATUS_BODY, "{}"));
		for (String type : List.of("authors", "publishers", "genres", "series")) {
			String body = "series".equals(type) ? SERIES_BODY : NAMED_BODY;
			String collection = "/api/v1/admin/" + type;
			String item = collection + "/" + ID;
			ops.add(new Operation(HttpMethod.GET, collection, null, null));
			ops.add(new Operation(HttpMethod.POST, collection, body, "{}"));
			ops.add(new Operation(HttpMethod.GET, item, null, null));
			ops.add(new Operation(HttpMethod.PUT, item, body, "{}"));
			ops.add(new Operation(HttpMethod.DELETE, item, null, null));
		}
		String offers = product + "/offers";
		String offerBody = "{\"salePrice\":5000,\"previousPrice\":9000,\"startsAt\":\"2026-01-01T00:00:00Z\",\"endsAt\":\"2026-02-01T00:00:00Z\"}";
		ops.add(new Operation(HttpMethod.GET, offers, null, null));
		ops.add(new Operation(HttpMethod.POST, offers, offerBody, "{}"));
		ops.add(new Operation(HttpMethod.PUT, offers + "/" + ID, offerBody, "{}"));
		ops.add(new Operation(HttpMethod.DELETE, offers + "/" + ID, null, null));
		ops.add(new Operation(HttpMethod.PUT, product + "/images",
				"{\"images\":[{\"url\":\"https://cdn.example.com/a.jpg\",\"altText\":\"a\"}]}", "{\"images\":\"x\"}"));
		String collections = "/api/v1/admin/collections";
		String collectionBody = "{\"slug\":\"coleccionismo\",\"title\":\"Coleccionismo\",\"position\":1}";
		String invalidCollectionBody = "{\"slug\":\"No Valido\",\"title\":\"\",\"position\":-1}";
		ops.add(new Operation(HttpMethod.GET, collections, null, null));
		ops.add(new Operation(HttpMethod.POST, collections, collectionBody, invalidCollectionBody));
		ops.add(new Operation(HttpMethod.GET, collections + "/" + ID, null, null));
		ops.add(new Operation(HttpMethod.PUT, collections + "/" + ID, collectionBody, invalidCollectionBody));
		ops.add(new Operation(HttpMethod.DELETE, collections + "/" + ID, null, null));
		ops.add(new Operation(HttpMethod.PUT, collections + "/" + ID + "/status", "{\"status\":\"PUBLISHED\"}",
				"{\"status\":\"X\"}"));
		ops.add(new Operation(HttpMethod.PUT, collections + "/" + ID + "/products", "{\"productIds\":[]}",
				"{\"productIds\":\"x\"}"));
		for (String type : List.of("authors", "publishers")) {
			ops.add(new Operation(HttpMethod.PUT, "/api/v1/admin/" + type + "/" + ID + "/profile",
					"{\"imageUrl\":\"https://img.example/a.jpg\"}", "{\"imageUrl\":\"http://x\"}"));
		}
		return ops.stream();
	}

	private String customerToken() {
		return this.tokens.token("customer-1", List.of("CUSTOMER"));
	}

	private EntityExchangeResult<String> exchange(HttpMethod method, String uri, String body, String bearer) {
		RestTestClient.RequestBodySpec request = this.client.method(method).uri(uri);
		if (bearer != null) {
			request = request.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer);
		}
		if (body == null) {
			return request.exchange().returnResult(String.class);
		}
		return request.contentType(MediaType.APPLICATION_JSON).body(body).exchange().returnResult(String.class);
	}

	record Operation(HttpMethod method, String validUri, String validBody, String invalidUri, String invalidBody) {

		Operation(HttpMethod method, String uri, String validBody, String invalidBody) {
			this(method, uri, validBody, uri, invalidBody);
		}

		String validPath() {
			int query = this.validUri.indexOf('?');
			return query < 0 ? this.validUri : this.validUri.substring(0, query);
		}

		@Override
		public String toString() {
			return this.method + " " + validPath();
		}

	}

}
