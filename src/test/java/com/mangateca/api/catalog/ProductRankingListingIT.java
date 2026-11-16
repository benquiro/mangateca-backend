package com.mangateca.api.catalog;

import static com.mangateca.api.ProblemDetailsAssertions.assertProblemDetails;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.application.ProductSalesRefreshService;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.platform.SharedGenerations;
import com.mangateca.api.platform.SharedGenerations.Region;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** US1: parámetros {@code sort}, {@code publishedFrom}/{@code publishedTo} y {@code available} del listado por HTTP. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@TestPropertySource(properties = "spring.cache.type=caffeine")
class ProductRankingListingIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final Instant BASE = Instant.parse("2026-01-01T00:00:00Z");

	@Autowired
	private RestTestClient client;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private CacheManager cacheManager;

	@Autowired
	private SharedGenerations generations;

	@Autowired
	private ProductSalesRefreshService salesRefresh;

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
		new OrderTestData(this.jdbc).clear();
		this.data.clear();
		this.cacheManager.getCacheNames().forEach(name -> this.cacheManager.getCache(name).clear());
	}

	@ParameterizedTest
	@ValueSource(strings = { "sort=popularity", "sort=bestSelling,asc", "sort=rating,asc", "publishedFrom=2026-12-01&publishedTo=2026-11-01",
			"publishedFrom=01-12-2026", "publishedTo=ayer", "available=quizá" })
	@DisplayName("US1 / FR-011: sort desconocido, rango invertido y fechas o booleanos mal formados responden 400")
	void shouldRejectInvalidParameters(String query) {
		EntityExchangeResult<String> result = get("/api/v1/products?" + query);

		assertProblemDetails(result, 400, "/api/v1/products");
	}

	@Test
	@DisplayName("US1 / FR-004: available=false o ausente no filtra; available=true deja solo con stock")
	void shouldApplyAvailableOnlyWhenTrue() {
		UUID stocked = this.data.product("Con stock", this.publisher).createdAt(BASE).insert();
		UUID empty = this.data.product("Sin stock", this.publisher).createdAt(BASE.plusSeconds(1)).insert();
		this.data.metrics(stocked, true, 0, 0, 0);
		this.data.metrics(empty, false, 0, 0, 0);

		assertThat(ids("/api/v1/products?available=true")).containsExactly(stocked);
		assertThat(ids("/api/v1/products?available=false")).containsExactlyInAnyOrder(stocked, empty);
		assertThat(ids("/api/v1/products")).containsExactlyInAnyOrder(stocked, empty);
	}

	@Test
	@DisplayName("SC-001: cada sección del inicio sale de una sola petición al listado")
	void shouldBuildEveryHomeSectionWithOneListingRequest() {
		LocalDate today = LocalDate.of(2026, 11, 15);
		UUID bestSeller = product("Más vendido", today.minusDays(40), 10, 0, 0);
		UUID topRated = product("Mejor valorado", today.minusDays(60), 0, 12, 54);
		UUID upcoming = product("Próximo lanzamiento", today.plusDays(10), 0, 0, 0);
		UUID thisMonth = product("Novedad del mes", today.minusDays(3), 1, 0, 0);

		assertThat(ids("/api/v1/products?sort=bestSelling&size=4").getFirst()).isEqualTo(bestSeller);
		assertThat(ids("/api/v1/products?sort=rating&size=4").getFirst()).isEqualTo(topRated);
		assertThat(ids("/api/v1/products?publishedFrom=" + today.plusDays(1) + "&sort=publicationDate"))
			.containsExactly(upcoming);
		assertThat(ids("/api/v1/products?publishedFrom=" + today.withDayOfMonth(1) + "&publishedTo=" + today
				+ "&sort=publicationDate,desc")).containsExactly(thisMonth);
	}

	@Test
	@DisplayName("R2: una página bestSelling cacheada refleja las ventas nuevas tras el siguiente refresco")
	void shouldNotServeStaleBestSellingPageAfterSalesRefresh() {
		UUID first = this.data.product("Primero", this.publisher).createdAt(BASE).insert();
		UUID second = this.data.product("Segundo", this.publisher).createdAt(BASE.plusSeconds(1)).insert();
		assertThat(ids("/api/v1/products?sort=bestSelling")).containsExactly(second, first);

		OrderTestData orders = new OrderTestData(this.jdbc);
		Instant paidAt = Instant.now().minusSeconds(3600);
		orders.order(UUID.randomUUID(), "ana@example.com", OrderStatus.DELIVERED, paidAt.minusSeconds(300), paidAt,
				java.util.Map.of(first, 3), java.util.Map.of(first, 1000L), java.util.Map.of());
		this.salesRefresh.refresh();

		assertThat(ids("/api/v1/products?sort=bestSelling")).containsExactly(first, second);
	}

	@Test
	@DisplayName("R3: una página rating cacheada deja de servirse al subir la generación RATINGS")
	void shouldNotServeStaleRatingPageAfterRatingsGeneration() {
		UUID first = this.data.product("Primero", this.publisher).createdAt(BASE).insert();
		UUID second = this.data.product("Segundo", this.publisher).createdAt(BASE.plusSeconds(1)).insert();
		assertThat(ids("/api/v1/products?sort=rating")).containsExactly(second, first);

		this.data.metrics(first, false, 0, 4, 20);
		this.generations.invalidate(Region.RATINGS);

		assertThat(ids("/api/v1/products?sort=rating")).containsExactly(first, second);
	}

	private UUID product(String title, LocalDate publicationDate, int units, int ratingCount, int ratingSum) {
		UUID id = this.data.product(title, this.publisher)
			.status(PublicationStatus.PUBLISHED)
			.publicationDate(publicationDate)
			.createdAt(BASE.plusSeconds(title.length()))
			.insert();
		this.data.metrics(id, true, units, ratingCount, ratingSum);
		return id;
	}

	private List<UUID> ids(String uri) {
		EntityExchangeResult<String> result = get(uri);
		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode content = MAPPER.readTree(result.getResponseBody()).get("content");
		List<UUID> ids = new ArrayList<>();
		content.forEach(node -> ids.add(UUID.fromString(node.get("id").asString())));
		return ids;
	}

	private EntityExchangeResult<String> get(String uri) {
		return this.client.get().uri(uri).exchange().returnResult(String.class);
	}

}
