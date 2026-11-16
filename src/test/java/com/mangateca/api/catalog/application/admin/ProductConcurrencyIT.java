package com.mangateca.api.catalog.application.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.awaitility.Awaitility;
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
import com.mangateca.api.catalog.support.CatalogTestData;
import tools.jackson.databind.json.JsonMapper;

/** Edge Cases (concurrencia): creaciones simultaneas de productos con HTTP real y PostgreSQL. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class ProductConcurrencyIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	private CatalogTestData data;

	private UUID publisher;

	private UUID author;

	private UUID genre;

	@BeforeEach
	void setUp() {
		this.data = new CatalogTestData(this.jdbc);
		this.data.clear();
		this.publisher = this.data.publisher("Editorial");
		this.author = this.data.author("Autor");
		this.genre = this.data.genre("Genero");
	}

	@AfterEach
	void tearDown() {
		// StockLevelInitializer runs asynchronously after each product creation; truncating while it inserts
		// into stock_levels deadlocks, so wait until every event publication has completed.
		Awaitility.await()
			.atMost(Duration.ofSeconds(15))
			.until(() -> this.jdbc.sql("SELECT count(*) FROM event_publication WHERE completion_date IS NULL")
				.query(Long.class)
				.single() == 0L);
		this.data.clear();
	}

	@Test
	@DisplayName("FR-009 / FR-022 / Edge Cases: dos POST simultaneos con el mismo ISBN dan un 201 y un 409 isbn-already-in-use")
	void shouldReturnOne201AndOne409WhenCreatingSameIsbnConcurrently() throws Exception {
		List<EntityExchangeResult<String>> results = postConcurrently(
				body("Producto A", "978-4-08-882011-8", null, null),
				body("Producto B", "9784088820118", null, null));

		assertOneCreatedAndOneConflict(results, "urn:mangateca:problem:isbn-already-in-use");
	}

	@Test
	@DisplayName("FR-009 / FR-022 / Edge Cases: dos POST simultaneos con la misma serie y volumen dan un 201 y un 409 volume-already-in-use")
	void shouldReturnOne201AndOne409WhenCreatingSameSeriesVolumeConcurrently() throws Exception {
		UUID series = this.data.series("Serie", "Descripcion");

		List<EntityExchangeResult<String>> results = postConcurrently(body("Volumen A", null, series, 5),
				body("Volumen B", null, series, 5));

		assertOneCreatedAndOneConflict(results, "urn:mangateca:problem:volume-already-in-use");
	}

	private static void assertOneCreatedAndOneConflict(List<EntityExchangeResult<String>> results, String type) {
		List<Integer> statuses = results.stream().map(r -> r.getStatus().value()).sorted().toList();
		assertThat(statuses).containsExactly(201, 409);
		EntityExchangeResult<String> conflict = results.stream()
			.filter(r -> r.getStatus().value() == 409)
			.findFirst()
			.orElseThrow();
		assertThat(MAPPER.readTree(conflict.getResponseBody()).path("type").asString()).isEqualTo(type);
	}

	@Test
	@DisplayName("US3 Escenario 1 / FR-011: dos administradores con la version N: el primer PUT da 200 y el segundo 409 stale-version, y la BD conserva lo del primero")
	void shouldReturn409StaleVersionForSecondPutWithSameVersion() {
		UUID id = insertPublished();

		EntityExchangeResult<String> first = put(id, replaceBody("Titulo del primero", 0));
		EntityExchangeResult<String> second = put(id, replaceBody("Titulo del segundo", 0));

		assertThat(first.getStatus().value()).isEqualTo(200);
		assertThat(second.getStatus().value()).isEqualTo(409);
		assertThat(MAPPER.readTree(second.getResponseBody()).path("type").asString())
			.isEqualTo("urn:mangateca:problem:stale-version");
		assertThat(this.jdbc.sql("SELECT title FROM products WHERE id = :id")
			.param("id", id)
			.query(String.class)
			.single()).isEqualTo("Titulo del primero");
		assertThat(this.jdbc.sql("SELECT version FROM products WHERE id = :id")
			.param("id", id)
			.query(Long.class)
			.single()).isEqualTo(MAPPER.readTree(first.getResponseBody()).path("version").asLong());
	}

	@Test
	@DisplayName("US3 Escenario 1 / FR-011 / SC-002: dos PUT simultaneos con la misma version dan un 200 y un 409 stale-version, nunca 500")
	void shouldReturnOne200AndOne409StaleVersionWhenReplacingConcurrently() throws Exception {
		UUID id = insertPublished();

		List<EntityExchangeResult<String>> results = concurrently(
				List.of(() -> put(id, replaceBody("Titulo A", 0)), () -> put(id, replaceBody("Titulo B", 0))));

		List<Integer> statuses = results.stream().map(r -> r.getStatus().value()).sorted().toList();
		assertThat(statuses).containsExactly(200, 409);
		EntityExchangeResult<String> conflict = results.stream()
			.filter(r -> r.getStatus().value() == 409)
			.findFirst()
			.orElseThrow();
		assertThat(MAPPER.readTree(conflict.getResponseBody()).path("type").asString())
			.isEqualTo("urn:mangateca:problem:stale-version");
		assertThat(this.jdbc.sql("SELECT version FROM products WHERE id = :id")
			.param("id", id)
			.query(Long.class)
			.single()).isEqualTo(1L);
	}

	private UUID insertPublished() {
		return this.data.product("Original", this.publisher).authors(this.author).genres(this.genre).insert();
	}

	private String replaceBody(String title, long version) {
		String base = body(title, null, null, null);
		return base.substring(0, base.length() - 1) + ",\"version\":" + version + "}";
	}

	private EntityExchangeResult<String> put(UUID id, String body) {
		return this.client.method(HttpMethod.PUT)
			.uri("/api/v1/admin/products/" + id)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + this.tokens.token("00000000-0000-0000-0000-0000000000a1", List.of("ADMIN"), "admin@example.com"))
			.contentType(MediaType.APPLICATION_JSON)
			.body(body)
			.exchange()
			.returnResult(String.class);
	}

	private List<EntityExchangeResult<String>> postConcurrently(String first, String second) throws Exception {
		return concurrently(List.of(() -> post(first), () -> post(second)));
	}

	private List<EntityExchangeResult<String>> concurrently(
			List<Callable<EntityExchangeResult<String>>> calls) throws Exception {
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);
		List<Callable<EntityExchangeResult<String>>> tasks = new ArrayList<>();
		for (Callable<EntityExchangeResult<String>> call : calls) {
			tasks.add(() -> {
				ready.countDown();
				start.await();
				return call.call();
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
				results.add(future.get());
			}
		}
		return results;
	}

	private String body(String title, String isbn, UUID series, Integer volume) {
		StringBuilder json = new StringBuilder("{\"type\":\"MANGA\",\"title\":\"").append(title)
			.append("\",\"synopsis\":\"Sinopsis\",\"authorIds\":[\"")
			.append(this.author)
			.append("\"],\"publisherId\":\"")
			.append(this.publisher)
			.append("\",\"genreIds\":[\"")
			.append(this.genre)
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
			.uri("/api/v1/admin/products")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + this.tokens.token("00000000-0000-0000-0000-0000000000a1", List.of("ADMIN"), "admin@example.com"))
			.contentType(MediaType.APPLICATION_JSON)
			.body(body)
			.exchange()
			.returnResult(String.class);
	}

}
