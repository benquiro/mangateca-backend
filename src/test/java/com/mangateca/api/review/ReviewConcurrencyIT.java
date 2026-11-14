package com.mangateca.api.review;

import static com.mangateca.api.review.support.ReviewClient.json;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.review.support.ReviewClient;
import com.mangateca.api.review.support.ReviewTestData;

/** 023 research R11: creación simultánea, edición frente a ocultación y borrado frente a ocultación. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class ReviewConcurrencyIT {

	private static final Instant NOW = Instant.parse("2026-11-12T15:00:00Z");

	private static final Instant EARLIER = Instant.parse("2026-11-01T12:00:00Z");

	private static final int REPETITIONS = 20;

	private static final String ALREADY_EXISTS = "urn:mangateca:problem:review-already-exists";

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MutableClock clock;

	@Autowired
	private ReviewTestData reviews;

	private ReviewClient client;

	private OrderTestData orders;

	private CatalogTestData catalog;

	private UUID product;

	private UUID ana;

	private UUID admin;

	@BeforeEach
	void setUp() {
		this.clock.set(NOW);
		this.client = new ReviewClient(this.restClient);
		this.orders = new OrderTestData(this.jdbc);
		this.catalog = new CatalogTestData(this.jdbc);
		clearAll();
		UUID publisher = this.catalog.publisher("Editorial " + UUID.randomUUID());
		this.product = this.catalog.product("Berserk 1", publisher).status(PublicationStatus.PUBLISHED).insert();
		this.ana = this.reviews.customer("Ana");
		this.admin = this.reviews.admin("Admin");
	}

	@AfterEach
	void tearDown() {
		clearAll();
	}

	private void clearAll() {
		this.reviews.clear();
		this.orders.clear();
		this.catalog.clear();
	}

	@Test
	@DisplayName("FR-003: 8 POST simultáneos del mismo cliente y producto → un 201, siete 409 already-exists y una fila")
	void shouldCreateOnlyOneReviewOnConcurrentPosts() throws Exception {
		this.orders.order(this.ana, this.reviews.email(this.ana), OrderStatus.DELIVERED, EARLIER, EARLIER,
				Map.of(this.product, 1), Map.of(this.product, 5000L), Map.of(this.product, "Berserk 1"));
		List<Callable<EntityExchangeResult<String>>> calls = new ArrayList<>();
		for (int i = 0; i < 8; i++) {
			calls.add(() -> this.client.create(Map.of("productId", this.product, "rating", 5), customerToken()));
		}

		List<EntityExchangeResult<String>> results = concurrently(calls);

		assertThat(statuses(results)).containsOnly(201, 409);
		assertThat(statuses(results).stream().filter(status -> status == 201)).hasSize(1);
		for (EntityExchangeResult<String> result : results) {
			if (result.getStatus().value() == 409) {
				assertThat(json(result).path("type").asString()).isEqualTo(ALREADY_EXISTS);
			}
		}
		assertThat(this.reviews.count()).isEqualTo(1);
	}

	@RepeatedTest(REPETITIONS)
	@DisplayName("R11: edición del autor y ocultación del administrador simultáneas → siempre HIDDEN con datos coherentes")
	void hiddenWinsOverConcurrentEdit() throws Exception {
		UUID id = this.reviews.review(this.product, this.ana, 3, "Normal", EARLIER);

		List<EntityExchangeResult<String>> results = concurrently(List.of(
				() -> this.client.update(id, Map.of("rating", 5, "comment", "Editada"), customerToken()),
				() -> this.client.changeStatus(id, Map.of("status", "HIDDEN", "reason", "Motivo"), adminToken())));

		EntityExchangeResult<String> edit = results.get(0);
		EntityExchangeResult<String> hide = results.get(1);
		assertThat(hide.getStatus().value()).isEqualTo(200);
		assertThat(edit.getStatus().value()).isIn(200, 409);
		Map<String, Object> row = this.reviews.row(id);
		assertThat(row.get("status")).isEqualTo("HIDDEN");
		assertThat(row.get("hidden_reason")).isEqualTo("Motivo");
		assertThat(row.get("hidden_by")).isEqualTo(this.admin);
		assertThat(row.get("hidden_at")).isNotNull();
	}

	@RepeatedTest(REPETITIONS)
	@DisplayName("R11: borrado del autor y ocultación simultáneos → sin 500; el borrado siempre da 204 y la fila no queda")
	void deleteAndHideNeverProduceServerErrors() throws Exception {
		UUID id = this.reviews.review(this.product, this.ana, 3, "Normal", EARLIER);

		List<EntityExchangeResult<String>> results = concurrently(List.of(() -> this.client.delete(id, customerToken()),
				() -> this.client.changeStatus(id, Map.of("status", "HIDDEN", "reason", "Motivo"), adminToken())));

		assertThat(results.get(0).getStatus().value()).isEqualTo(204);
		assertThat(results.get(1).getStatus().value()).isIn(200, 404);
		assertThat(this.reviews.exists(id)).isFalse();
	}

	private List<EntityExchangeResult<String>> concurrently(List<Callable<EntityExchangeResult<String>>> calls)
			throws Exception {
		ExecutorService executor = Executors.newFixedThreadPool(calls.size());
		try {
			CountDownLatch ready = new CountDownLatch(calls.size());
			CountDownLatch go = new CountDownLatch(1);
			List<Future<EntityExchangeResult<String>>> futures = new ArrayList<>();
			for (Callable<EntityExchangeResult<String>> call : calls) {
				futures.add(executor.submit(() -> {
					ready.countDown();
					go.await();
					return call.call();
				}));
			}
			ready.await();
			go.countDown();
			List<EntityExchangeResult<String>> results = new ArrayList<>();
			for (Future<EntityExchangeResult<String>> future : futures) {
				results.add(future.get());
			}
			return results;
		}
		finally {
			executor.shutdownNow();
		}
	}

	private static List<Integer> statuses(List<EntityExchangeResult<String>> results) {
		return results.stream().map(result -> result.getStatus().value()).toList();
	}

	private String customerToken() {
		return this.tokens.token(this.ana.toString(), List.of("CUSTOMER"), this.reviews.email(this.ana));
	}

	private String adminToken() {
		return this.tokens.token(this.admin.toString(), List.of("ADMIN"), this.reviews.email(this.admin));
	}

}
