package com.mangateca.api.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.application.StockAdjustmentCommand;
import com.mangateca.api.inventory.application.StockAdjustmentService;
import com.mangateca.api.inventory.domain.AdjustmentReason;
import com.mangateca.api.inventory.domain.AdminRef;
import com.mangateca.api.inventory.support.InventoryTestData;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** US2 / FR-005: el campo {@code available} de cada tarjeta del listado. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@AutoConfigureRestTestClient
@TestPropertySource(properties = "spring.cache.type=caffeine")
class ProductAvailabilityListingIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final Instant BASE = Instant.parse("2026-01-01T00:00:00Z");

	private static final AdminRef ADMIN = new AdminRef(UUID.randomUUID(), "admin@example.com");

	@Autowired
	private RestTestClient client;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private CacheManager cacheManager;

	@Autowired
	private StockAdjustmentService adjustments;

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	private CatalogTestData data;

	private InventoryTestData inventory;

	private UUID stocked;

	private UUID empty;

	@BeforeEach
	void setUp() {
		this.data = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		clear();
		UUID publisher = this.data.publisher("Editorial");
		this.stocked = this.data.product("Con stock", publisher).createdAt(BASE).insert();
		this.empty = this.data.product("Sin stock", publisher).createdAt(BASE.plusSeconds(1)).insert();
		this.inventory.stock(this.stocked, 3, 0);
		this.inventory.stock(this.empty, 0, 0);
		this.data.metrics(this.stocked, true, 0, 0, 0);
		this.data.metrics(this.empty, false, 0, 0, 0);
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
	@DisplayName("US2 Escenario 1 / FR-005: available de cada tarjeta coincide con listStockAvailabilities")
	void shouldMatchStockAvailabilityEndpoint() {
		Map<UUID, Boolean> listed = availableByIdFromListing();

		Map<UUID, Boolean> reported = new HashMap<>();
		JsonNode body = json(get("/api/v1/stock-availabilities?productIds=" + this.stocked + "&productIds=" + this.empty));
		body.forEach(node -> reported.put(UUID.fromString(node.get("productId").asString()),
				node.get("available").asBoolean()));

		assertThat(listed).containsEntry(this.stocked, true).containsEntry(this.empty, false);
		assertThat(listed).isEqualTo(reported);
	}

	@Test
	@WithMockUser(roles = "ADMIN")
	@DisplayName("US2 / FR-005: con la página cacheada, un cambio de stock se refleja en la siguiente petición")
	void shouldNotServeStaleAvailabilityFromCachedPage() {
		assertThat(availableByIdFromListing()).containsEntry(this.stocked, true);

		this.adjustments.adjust(new StockAdjustmentCommand(this.stocked, -3, AdjustmentReason.LOSS, null, 0, ADMIN));

		assertThat(availableByIdFromListing()).containsEntry(this.stocked, false);
	}

	@Test
	@DisplayName("US2 / FR-005, IV: la marca cuesta una sola consulta de métricas por página, sin importar su tamaño")
	void shouldReadAvailabilityWithSingleExtraQueryPerPage() {
		availableByIdFromListing();
		Statistics statistics = this.entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		statistics.clear();

		availableByIdFromListing();

		long metricQueries = Arrays.stream(statistics.getQueries())
			.filter(query -> query.contains("ProductMetric"))
			.mapToLong(query -> statistics.getQueryStatistics(query).getExecutionCount())
			.sum();
		assertThat(metricQueries).isEqualTo(1);
	}

	@Test
	@DisplayName("US2 / FR-005, SC-002: los volúmenes de una serie traen available y página + recuentos salen de 2 peticiones")
	void shouldExposeAvailabilityInSeriesVolumesAndFacetsInOneMoreRequest() {
		UUID series = this.data.series("Serie", "Descripción");
		UUID volume = this.data.product("Volumen 1", this.data.publisher("Otra")).series(series, 1).insert();
		this.data.metrics(volume, true, 0, 0, 0);

		JsonNode volumes = json(get("/api/v1/series/" + series + "/volumes")).get("content");
		assertThat(volumes.get(0).get("available").asBoolean()).isTrue();

		JsonNode page = json(get("/api/v1/products"));
		JsonNode facets = json(get("/api/v1/product-facets"));
		assertThat(facets.get("total").asLong()).isEqualTo(page.get("page").get("totalElements").asLong());
	}

	private Map<UUID, Boolean> availableByIdFromListing() {
		Map<UUID, Boolean> flags = new HashMap<>();
		json(get("/api/v1/products")).get("content")
			.forEach(node -> flags.put(UUID.fromString(node.get("id").asString()), node.get("available").asBoolean()));
		return flags;
	}

	private JsonNode json(EntityExchangeResult<String> result) {
		assertThat(result.getStatus().value()).isEqualTo(200);
		return MAPPER.readTree(result.getResponseBody());
	}

	private EntityExchangeResult<String> get(String uri) {
		return this.client.get().uri(uri).exchange().returnResult(String.class);
	}

}
