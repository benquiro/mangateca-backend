package com.mangateca.api.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import tools.jackson.databind.json.JsonMapper;

/** US2 Escenario 6 / FR-007 / SC-003: ajustes concurrentes con la misma versión; solo uno gana y nada se pierde. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class StockConcurrencyIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final String STALE = "urn:mangateca:problem:stale-stock-version";

	private static final int THREADS = 8;

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private UUID publisher;

	@BeforeEach
	void cleanCatalog() {
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		this.catalog.clear();
		this.publisher = this.catalog.publisher("Editorial");
	}

	@AfterEach
	void cleanUp() {
		this.catalog.clear();
	}

	@Test
	@DisplayName("US2 escenario 6: el segundo ajuste con la misma versión responde 409 stale-stock-version")
	void shouldRejectSecondAdjustmentWithSameVersion() {
		UUID product = this.catalog.product("Concurrente", this.publisher).insert();
		this.inventory.stock(product, 10, 3);

		EntityExchangeResult<String> first = restock(product, 3);
		EntityExchangeResult<String> second = restock(product, 3);

		assertThat(first.getStatus().value()).isEqualTo(201);
		assertThat(second.getStatus().value()).isEqualTo(409);
		assertThat(MAPPER.readTree(second.getResponseBody()).path("type").asString()).isEqualTo(STALE);
		Map<String, Object> row = this.inventory.findStock(product).orElseThrow();
		assertThat(((Number) row.get("quantity")).intValue()).isEqualTo(11);
		assertThat(this.inventory.stockVersions(product)).containsExactly(4L);
	}

	@Test
	@DisplayName("FR-007 / SC-003: con 8 ajustes simultáneos de la misma versión gana exactamente uno, sin 500")
	void shouldAcceptExactlyOneOfConcurrentAdjustments() throws Exception {
		UUID product = this.catalog.product("Carrera", this.publisher).insert();
		this.inventory.stock(product, 10, 3);
		CountDownLatch start = new CountDownLatch(1);
		List<Future<EntityExchangeResult<String>>> futures = new ArrayList<>();

		ExecutorService executor = Executors.newFixedThreadPool(THREADS);
		try {
			for (int i = 0; i < THREADS; i++) {
				futures.add(executor.submit(() -> {
					start.await();
					return restock(product, 3);
				}));
			}
			start.countDown();
			int created = 0;
			int stale = 0;
			for (Future<EntityExchangeResult<String>> future : futures) {
				EntityExchangeResult<String> result = future.get(30, TimeUnit.SECONDS);
				int status = result.getStatus().value();
				assertThat(status).isIn(201, 409);
				if (status == 201) {
					created++;
				}
				else {
					assertThat(MAPPER.readTree(result.getResponseBody()).path("type").asString()).isEqualTo(STALE);
					stale++;
				}
			}
			assertThat(created).isEqualTo(1);
			assertThat(stale).isEqualTo(THREADS - 1);
		}
		finally {
			executor.shutdownNow();
		}
		Map<String, Object> row = this.inventory.findStock(product).orElseThrow();
		assertThat(((Number) row.get("quantity")).intValue()).isEqualTo(11);
		assertThat(this.inventory.stockVersions(product)).containsExactly(4L);
	}

	@Test
	@DisplayName("SC-003 / R7: los ajustes aceptados forman la secuencia de versiones 1..N sin huecos")
	void shouldRecordGaplessVersions() {
		UUID product = this.catalog.product("Secuencia", this.publisher).insert();

		for (long version = 0; version < 5; version++) {
			assertThat(restock(product, version).getStatus().value()).isEqualTo(201);
		}

		assertThat(this.inventory.stockVersions(product)).containsExactly(1L, 2L, 3L, 4L, 5L);
	}

	private EntityExchangeResult<String> restock(UUID product, long version) {
		return this.client.post()
			.uri("/api/v1/admin/products/" + product + "/stock-movements")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken())
			.contentType(MediaType.APPLICATION_JSON)
			.body("""
					{"delta":1,"reason":"RESTOCK","version":%d}""".formatted(version))
			.exchange()
			.returnResult(String.class);
	}

	private String adminToken() {
		UUID adminId = UUID.randomUUID();
		return this.tokens.token(adminId.toString(), List.of("ADMIN"), "admin-" + adminId + "@example.com");
	}

}
