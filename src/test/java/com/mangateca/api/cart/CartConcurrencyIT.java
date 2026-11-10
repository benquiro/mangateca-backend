package com.mangateca.api.cart;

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
import java.util.function.Supplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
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
import com.mangateca.api.cart.support.CartClient;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;

/**
 * FR-015 / Edge Cases (concurrencia) / research R5: operaciones simultáneas del mismo cliente se serializan sobre la
 * fila del carrito; los agregados se suman, fijar aplica el último cambio y nunca hay 500.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class CartConcurrencyIT {

	private static final int REPETITIONS = 20;

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	private CartClient client;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private CartTestData carts;

	private UUID customerId;

	private String token;

	@BeforeEach
	void setUp() {
		this.client = new CartClient(this.restClient);
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		this.carts = new CartTestData(this.jdbc);
		this.carts.clear();
		this.catalog.clear();
		this.customerId = UUID.randomUUID();
		this.token = this.tokens.token(this.customerId.toString(), List.of("CUSTOMER"));
	}

	@RepeatedTest(REPETITIONS)
	@DisplayName("Concurrencia 1: dos agregados simultáneos de 1 unidad sobre una línea existente se suman")
	void shouldSumConcurrentAddsOnExistingCart() throws Exception {
		UUID product = published(5);
		this.carts.cart(this.customerId);

		List<EntityExchangeResult<String>> results = concurrently(() -> this.client.add(product, 1, this.token),
				() -> this.client.add(product, 1, this.token));

		assertThat(statuses(results)).containsExactly(200, 200);
		assertThat(this.carts.lines(this.customerId)).singleElement()
			.satisfies(line -> assertThat(line.get("quantity")).isEqualTo(2));
	}

	@RepeatedTest(REPETITIONS)
	@DisplayName("Concurrencia 2: dos primeros agregados sin carrito previo crean una sola fila, sin 500")
	void shouldCreateSingleCartOnConcurrentFirstAdds() throws Exception {
		UUID product = published(5);

		List<EntityExchangeResult<String>> results = concurrently(() -> this.client.add(product, 1, this.token),
				() -> this.client.add(product, 1, this.token));

		assertThat(statuses(results)).containsExactly(200, 200);
		long rows = this.jdbc.sql("SELECT count(*) FROM carts WHERE customer_id = :id")
			.param("id", this.customerId)
			.query(Long.class)
			.single();
		assertThat(rows).isEqualTo(1);
		assertThat(this.carts.lines(this.customerId)).singleElement()
			.satisfies(line -> assertThat(line.get("quantity")).isEqualTo(2));
	}

	@RepeatedTest(REPETITIONS)
	@DisplayName("Concurrencia 3: agregar y vaciar a la vez responden 200; el carrito queda vacío o con P")
	void shouldSerializeAddAndClear() throws Exception {
		UUID product = published(5);
		this.carts.cart(this.customerId);

		List<EntityExchangeResult<String>> results = concurrently(() -> this.client.add(product, 1, this.token),
				() -> this.client.clear(this.token));

		assertThat(statuses(results)).containsExactly(200, 200);
		List<Map<String, Object>> lines = this.carts.lines(this.customerId);
		assertThat(lines).hasSizeLessThanOrEqualTo(1);
		lines.forEach(line -> {
			assertThat(line.get("product_id")).isEqualTo(product);
			assertThat(line.get("quantity")).isEqualTo(1);
		});
	}

	@RepeatedTest(REPETITIONS)
	@DisplayName("Concurrencia 4: dos PUT simultáneos (3 y 4) responden 200 y gana uno de los dos valores")
	void shouldApplyLastOfConcurrentSets() throws Exception {
		UUID product = published(5);
		UUID cartId = this.carts.cart(this.customerId);
		this.carts.line(cartId, product, 1, 1);

		List<EntityExchangeResult<String>> results = concurrently(
				() -> this.client.setQuantity(product, 3, this.token),
				() -> this.client.setQuantity(product, 4, this.token));

		assertThat(statuses(results)).containsExactly(200, 200);
		assertThat(this.carts.lines(this.customerId)).singleElement()
			.satisfies(line -> assertThat(line.get("quantity")).isIn(3, 4));
	}

	/** Lanza ambas llamadas a la vez (mismo latch) y devuelve sus respuestas en el orden de los argumentos. */
	private static List<EntityExchangeResult<String>> concurrently(Supplier<EntityExchangeResult<String>> first,
			Supplier<EntityExchangeResult<String>> second) throws Exception {
		CountDownLatch start = new CountDownLatch(1);
		try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
			List<Future<EntityExchangeResult<String>>> futures = List.of(first, second)
				.stream()
				.map(call -> executor.submit(() -> {
					start.await();
					return call.get();
				}))
				.toList();
			start.countDown();
			List<EntityExchangeResult<String>> results = new ArrayList<>();
			for (Future<EntityExchangeResult<String>> future : futures) {
				results.add(future.get(30, TimeUnit.SECONDS));
			}
			return results;
		}
	}

	private static List<Integer> statuses(List<EntityExchangeResult<String>> results) {
		return results.stream().map(result -> result.getStatus().value()).toList();
	}

	private UUID published(int stock) {
		return CartTestData.publishedProduct(this.catalog, this.inventory, "P " + UUID.randomUUID(), 1000, stock);
	}

}
