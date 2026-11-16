package com.mangateca.api.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.EntityManagerFactory;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.catalog.support.QueryCounter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** US2 / R6: caché de recuentos (solo sin precio ni {@code available=true}) y respaldo difuso coherente con el listado. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@AutoConfigureRestTestClient
@TestPropertySource(properties = "spring.cache.type=caffeine")
class ProductFacetCachingIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	@Autowired
	private RestTestClient client;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private CacheManager cacheManager;

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	private CatalogTestData data;

	@BeforeEach
	void setUp() {
		this.data = new CatalogTestData(this.jdbc);
		clear();
		UUID publisher = this.data.publisher("Editorial");
		UUID product = this.data.product("Berserk", publisher).createdAt(Instant.parse("2026-01-01T00:00:00Z")).insert();
		this.data.metrics(product, true, 0, 0, 0);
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
	@DisplayName("R6: sin precio ni available la segunda lectura no consulta la base; con ellos, sí")
	void shouldCacheFacetsOnlyWithoutPriceOrAvailableFilters() {
		QueryCounter queries = new QueryCounter(this.entityManagerFactory);
		for (String uri : new String[] { "/api/v1/product-facets", "/api/v1/product-facets?q=berserk" }) {
			get(uri);
			queries.reset();
			get(uri);
			assertThat(queries.count()).as(uri).isZero();
		}
		for (String uri : new String[] { "/api/v1/product-facets?minPrice=1", "/api/v1/product-facets?maxPrice=99999999",
				"/api/v1/product-facets?available=true" }) {
			get(uri);
			queries.reset();
			get(uri);
			assertThat(queries.count()).as(uri).isPositive();
		}
	}

	@Test
	@DisplayName("R6 / SC-004: con una errata en q, total coincide con totalElements del listado (respaldo difuso)")
	void shouldMatchListingTotalOnFuzzyFallback() {
		JsonNode facets = get("/api/v1/product-facets?q=berserc");
		JsonNode page = get("/api/v1/products?q=berserc");

		assertThat(page.get("page").get("totalElements").asLong()).isEqualTo(1);
		assertThat(facets.get("total").asLong()).isEqualTo(1);
	}

	private JsonNode get(String uri) {
		var result = this.client.get().uri(uri).exchange().returnResult(String.class);
		assertThat(result.getStatus().value()).isEqualTo(200);
		return MAPPER.readTree(result.getResponseBody());
	}

}
