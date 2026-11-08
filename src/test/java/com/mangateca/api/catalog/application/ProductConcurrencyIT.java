package com.mangateca.api.catalog.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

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

	private List<EntityExchangeResult<String>> postConcurrently(String first, String second) throws Exception {
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);
		List<Callable<EntityExchangeResult<String>>> tasks = new ArrayList<>();
		for (String body : List.of(first, second)) {
			tasks.add(() -> {
				ready.countDown();
				start.await();
				return post(body);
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
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + this.tokens.token("admin-1", List.of("ADMIN")))
			.contentType(MediaType.APPLICATION_JSON)
			.body(body)
			.exchange()
			.returnResult(String.class);
	}

}
