package com.mangateca.api.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** US5 / FR-012–FR-014, SC-006: ofertas con vigencia exacta, precio efectivo y filtros por precio y oferta. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@TestPropertySource(properties = "spring.cache.type=caffeine")
class ProductOfferIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private CacheManager cacheManager;

	@Autowired
	private MutableClock clock;

	private CatalogTestData data;

	private UUID publisher;

	private Instant now;

	@BeforeEach
	void setUp() {
		this.now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
		this.clock.set(this.now);
		this.data = new CatalogTestData(this.jdbc);
		clear();
		this.publisher = this.data.publisher("Editorial");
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
	@DisplayName("US5 escenario 1: listado y ficha con price efectivo y offer {salePrice, previousPrice, endsAt}")
	void shouldShowEffectivePriceAndOfferInListingAndDetail() {
		UUID product = product("En oferta", 10000);
		Instant ends = this.now.plus(Duration.ofDays(2));
		offer(product, 7000, 10000, this.now.minusSeconds(60), ends, 201);

		JsonNode card = card(get("/api/v1/products"), product);
		JsonNode detail = get("/api/v1/products/" + product);

		assertThat(card.path("price").asLong()).isEqualTo(7000);
		assertThat(card.path("offer").path("salePrice").asLong()).isEqualTo(7000);
		assertThat(card.path("offer").path("previousPrice").asLong()).isEqualTo(10000);
		assertThat(Instant.parse(card.path("offer").path("endsAt").asString())).isEqualTo(ends);
		assertThat(detail.path("price").asLong()).isEqualTo(7000);
		assertThat(detail.path("offer").path("previousPrice").asLong()).isEqualTo(10000);
	}

	@Test
	@DisplayName("US5 escenario 2: una oferta futura o vencida no aparece y el price es el normal")
	void shouldIgnoreFutureAndExpiredOffers() {
		UUID future = product("Futura", 10000);
		UUID expired = product("Vencida", 10000);
		offer(future, 5000, 10000, this.now.plusSeconds(3600), this.now.plusSeconds(7200), 201);
		offer(expired, 5000, 10000, this.now.minusSeconds(7200), this.now.minusSeconds(3600), 201);

		JsonNode page = get("/api/v1/products");

		for (UUID id : List.of(future, expired)) {
			assertThat(card(page, id).path("price").asLong()).isEqualTo(10000);
			assertThat(card(page, id).has("offer") && !card(page, id).path("offer").isNull()).isFalse();
			assertThat(get("/api/v1/products/" + id).path("price").asLong()).isEqualTo(10000);
		}
	}

	@Test
	@DisplayName("US5 escenario 3: onSale=true deja solo los productos con oferta vigente; onSale=false no filtra")
	void shouldFilterByOnSale() {
		UUID sale = product("Con oferta", 10000);
		UUID normal = product("Normal", 10000);
		offer(sale, 5000, 10000, this.now.minusSeconds(60), this.now.plusSeconds(3600), 201);

		assertThat(ids(get("/api/v1/products?onSale=true"))).containsExactly(sale);
		assertThat(ids(get("/api/v1/products?onSale=false"))).containsExactlyInAnyOrder(sale, normal);
		assertThat(get("/api/v1/product-facets?onSale=true").path("total").asInt()).isEqualTo(1);
	}

	@Test
	@DisplayName("US5 escenario 4: previousPrice <= salePrice o endsAt <= startsAt dan 400 con el campo en errors")
	void shouldRejectIncoherentOffers() {
		UUID product = product("P", 10000);
		String uri = "/api/v1/admin/products/" + product + "/offers";

		EntityExchangeResult<String> prices = admin(uri, "POST", body(5000, 5000, this.now, this.now.plusSeconds(60)));
		EntityExchangeResult<String> period = admin(uri, "POST", body(5000, 6000, this.now.plusSeconds(60), this.now));
		EntityExchangeResult<String> missing = admin(uri, "POST", "{}");

		assertThat(prices.getStatus().value()).isEqualTo(400);
		assertThat(prices.getResponseBody()).contains("previousPrice");
		assertThat(period.getStatus().value()).isEqualTo(400);
		assertThat(period.getResponseBody()).contains("endsAt");
		assertThat(missing.getStatus().value()).isEqualTo(400);
	}

	@Test
	@DisplayName("US5: una oferta solapada responde 409 offer-overlap; una contigua, no")
	void shouldRejectOverlappingOffers() {
		UUID product = product("P", 10000);
		Instant start = this.now.plusSeconds(3600);
		Instant end = this.now.plusSeconds(7200);
		offer(product, 5000, 10000, start, end, 201);

		EntityExchangeResult<String> overlapping = admin("/api/v1/admin/products/" + product + "/offers", "POST",
				body(4000, 10000, start.plusSeconds(60), end.plusSeconds(60)));
		assertThat(overlapping.getStatus().value()).isEqualTo(409);
		assertThat(overlapping.getResponseBody()).contains("offer-overlap");

		offer(product, 4000, 10000, end, end.plusSeconds(3600), 201);
	}

	@Test
	@DisplayName("US5: editar una oferta para que se solape con otra responde 409 offer-overlap y no la modifica")
	void shouldRejectUpdatingAnOfferIntoAnOverlap() {
		UUID product = product("P", 10000);
		Instant start = this.now.plusSeconds(3600);
		Instant end = this.now.plusSeconds(7200);
		offer(product, 5000, 10000, start, end, 201);
		JsonNode second = MAPPER.readTree(offer(product, 4000, 10000, end, end.plusSeconds(3600), 201).getResponseBody());
		String uri = "/api/v1/admin/products/" + product + "/offers/" + second.path("id").asString();

		EntityExchangeResult<String> overlapping = admin(uri, "PUT",
				body(4000, 10000, start.plusSeconds(60), end.plusSeconds(3600)));

		assertThat(overlapping.getStatus().value()).as(overlapping.getResponseBody()).isEqualTo(409);
		assertThat(overlapping.getResponseBody()).contains("offer-overlap");
		JsonNode unchanged = MAPPER.readTree(admin("/api/v1/admin/products/" + product + "/offers", "GET", null)
			.getResponseBody());
		assertThat(unchanged.get(1).path("startsAt").asString()).isEqualTo(end.toString());
	}

	@Test
	@DisplayName("US5: dos altas solapadas concurrentes dejan una sola oferta (el respaldo 23P01 responde 409)")
	void shouldKeepOneOfferUnderConcurrentOverlappingCreations() throws Exception {
		UUID product = product("P", 10000);
		CountDownLatch go = new CountDownLatch(1);
		List<CompletableFuture<Integer>> calls = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			long sale = 4000 + i;
			calls.add(CompletableFuture.supplyAsync(() -> {
				await(go);
				return admin("/api/v1/admin/products/" + product + "/offers", "POST",
						body(sale, 10000, this.now.plusSeconds(60), this.now.plusSeconds(3600))).getStatus().value();
			}));
		}
		go.countDown();
		List<Integer> statuses = new ArrayList<>();
		for (CompletableFuture<Integer> call : calls) {
			statuses.add(call.get());
		}

		assertThat(statuses).containsOnly(201, 409);
		assertThat(statuses.stream().filter(status -> status == 201)).hasSize(1);
		assertThat(this.jdbc.sql("SELECT count(*) FROM product_offers WHERE product_id = :p")
			.param("p", product)
			.query(Long.class)
			.single()).isEqualTo(1L);
	}

	@Test
	@DisplayName("US5 / SC-006: la oferta deja de mostrarse en el instante exacto aunque la página esté cacheada")
	void shouldStopShowingOfferAtTheExactInstantWithCachedPage() {
		UUID product = product("P", 10000);
		Instant ends = this.now.plusSeconds(600);
		offer(product, 7000, 10000, this.now.minusSeconds(60), ends, 201);
		assertThat(card(get("/api/v1/products"), product).path("price").asLong()).isEqualTo(7000);
		assertThat(get("/api/v1/products/" + product).path("price").asLong()).isEqualTo(7000);

		this.clock.set(ends.minusMillis(1));
		assertThat(card(get("/api/v1/products"), product).path("price").asLong()).isEqualTo(7000);
		this.clock.set(ends);
		JsonNode card = card(get("/api/v1/products"), product);

		assertThat(card.path("price").asLong()).isEqualTo(10000);
		assertThat(card.path("offer").isMissingNode() || card.path("offer").isNull()).isTrue();
		assertThat(get("/api/v1/products/" + product).path("price").asLong()).isEqualTo(10000);
		assertThat(ids(get("/api/v1/products?onSale=true"))).isEmpty();
	}

	@Test
	@DisplayName("US5 / SC-006: una oferta futura entra en vigor en su instante exacto con la página cacheada")
	void shouldStartShowingOfferAtTheExactInstantWithCachedPage() {
		UUID product = product("P", 10000);
		Instant starts = this.now.plusSeconds(600);
		offer(product, 7000, 10000, starts, starts.plusSeconds(3600), 201);
		assertThat(card(get("/api/v1/products"), product).path("price").asLong()).isEqualTo(10000);

		this.clock.set(starts.minusMillis(1));
		assertThat(card(get("/api/v1/products"), product).path("price").asLong()).isEqualTo(10000);
		this.clock.set(starts);

		assertThat(card(get("/api/v1/products"), product).path("price").asLong()).isEqualTo(7000);
	}

	@Test
	@DisplayName("US5 / FR-013: minPrice, maxPrice y sort=price usan el precio efectivo")
	void shouldUseEffectivePriceForRangeAndSort() {
		UUID discounted = product("Rebajado", 10000);
		UUID cheap = product("Barato", 8000);
		UUID expensive = product("Caro", 12000);
		offer(discounted, 6000, 10000, this.now.minusSeconds(60), this.now.plusSeconds(3600), 201);

		assertThat(ids(get("/api/v1/products?maxPrice=7000"))).containsExactly(discounted);
		assertThat(ids(get("/api/v1/products?minPrice=9000"))).containsExactly(expensive);
		assertThat(ids(get("/api/v1/products?sort=price,asc"))).containsExactly(discounted, cheap, expensive);
		assertThat(ids(get("/api/v1/products?sort=price,desc"))).containsExactly(expensive, cheap, discounted);
	}

	@Test
	@DisplayName("US5: listar, editar y borrar ofertas; el cambio se refleja en la siguiente petición")
	void shouldListUpdateAndDeleteOffers() {
		UUID product = product("P", 10000);
		String uri = "/api/v1/admin/products/" + product + "/offers";
		JsonNode created = MAPPER.readTree(offer(product, 7000, 10000, this.now.minusSeconds(60),
				this.now.plusSeconds(3600), 201).getResponseBody());
		assertThat(created.path("active").asBoolean()).isTrue();
		assertThat(card(get("/api/v1/products"), product).path("price").asLong()).isEqualTo(7000);

		EntityExchangeResult<String> updated = admin(uri + "/" + created.path("id").asString(), "PUT",
				body(6000, 10000, this.now.minusSeconds(60), this.now.plusSeconds(3600)));
		assertThat(updated.getStatus().value()).isEqualTo(200);
		assertThat(card(get("/api/v1/products"), product).path("price").asLong()).isEqualTo(6000);
		assertThat(MAPPER.readTree(admin(uri, "GET", null).getResponseBody())).hasSize(1);

		assertThat(admin(uri + "/" + created.path("id").asString(), "DELETE", null).getStatus().value()).isEqualTo(204);
		assertThat(card(get("/api/v1/products"), product).path("price").asLong()).isEqualTo(10000);
		assertThat(admin(uri + "/" + UUID.randomUUID(), "DELETE", null).getStatus().value()).isEqualTo(404);
		assertThat(admin("/api/v1/admin/products/" + UUID.randomUUID() + "/offers", "GET", null).getStatus().value())
			.isEqualTo(404);
	}

	private UUID product(String title, long price) {
		return this.data.product(title, this.publisher).price(price).insert();
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await();
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private static String body(long sale, long previous, Instant starts, Instant ends) {
		return "{\"salePrice\":" + sale + ",\"previousPrice\":" + previous + ",\"startsAt\":\"" + starts
				+ "\",\"endsAt\":\"" + ends + "\"}";
	}

	private EntityExchangeResult<String> offer(UUID product, long sale, long previous, Instant starts, Instant ends,
			int expectedStatus) {
		EntityExchangeResult<String> result = admin("/api/v1/admin/products/" + product + "/offers", "POST",
				body(sale, previous, starts, ends));
		assertThat(result.getStatus().value()).as(result.getResponseBody()).isEqualTo(expectedStatus);
		return result;
	}

	private EntityExchangeResult<String> admin(String uri, String method, String body) {
		String token = this.tokens.token("00000000-0000-0000-0000-0000000000a1", List.of("ADMIN"), "admin@example.com");
		RestTestClient.RequestBodySpec request = this.client.method(org.springframework.http.HttpMethod.valueOf(method))
			.uri(uri)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
		if (body == null) {
			return request.exchange().returnResult(String.class);
		}
		return request.contentType(MediaType.APPLICATION_JSON).body(body).exchange().returnResult(String.class);
	}

	private JsonNode get(String uri) {
		EntityExchangeResult<String> result = this.client.get().uri(uri).exchange().returnResult(String.class);
		assertThat(result.getStatus().value()).as(uri).isEqualTo(200);
		return MAPPER.readTree(result.getResponseBody());
	}

	private static List<UUID> ids(JsonNode page) {
		List<UUID> ids = new ArrayList<>();
		page.path("content").forEach(card -> ids.add(UUID.fromString(card.path("id").asString())));
		return ids;
	}

	private static JsonNode card(JsonNode page, UUID id) {
		for (JsonNode card : page.path("content")) {
			if (card.path("id").asString().equals(id.toString())) {
				return card;
			}
		}
		throw new AssertionError("el producto " + id + " no está en la página");
	}

}
