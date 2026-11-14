package com.mangateca.api.wishlist;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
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
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.wishlist.support.WishlistClient;
import com.mangateca.api.wishlist.support.WishlistTestData;

/** 024 research R8 y R4: altas simultáneas (mismo producto y 101.º) y reposiciones simultáneas (FR-003, FR-004, FR-011). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class WishlistConcurrencyIT {

	private static final Instant NOW = Instant.parse("2026-11-13T15:00:00Z");

	private static final int THREADS = 8;

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MutableClock clock;

	@Autowired
	private WishlistTestData wishlist;

	private WishlistClient client;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private UUID publisher;

	private UUID ana;

	@BeforeEach
	void setUp() {
		this.clock.set(NOW);
		this.client = new WishlistClient(this.restClient);
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		clearAll();
		this.publisher = this.catalog.publisher("Editorial " + UUID.randomUUID());
		this.ana = this.wishlist.customer("ana@example.com");
	}

	@AfterEach
	void tearDown() {
		clearAll();
	}

	private void clearAll() {
		this.wishlist.clear();
		this.catalog.clear();
	}

	private String token(UUID customer) {
		return this.tokens.token(customer.toString(), List.of("CUSTOMER"), this.wishlist.email(customer));
	}

	private UUID published(String title) {
		return this.catalog.product(title, this.publisher).status(PublicationStatus.PUBLISHED).insert();
	}

	@Test
	@DisplayName("FR-003: 8 PUT simultáneos del mismo producto → todos 204 y una sola fila")
	void shouldAddTheSameProductOnlyOnce() throws Exception {
		UUID product = published("Berserk 1");
		String token = token(this.ana);

		List<EntityExchangeResult<String>> results = concurrently(
				java.util.Collections.nCopies(THREADS, () -> this.client.add(product, token)));

		assertThat(statuses(results)).containsOnly(204);
		assertThat(this.wishlist.countItems(this.ana)).isEqualTo(1);
	}

	@Test
	@DisplayName("FR-004 / R8: con 99 elementos, 8 PUT simultáneos de productos distintos → un 204, siete 409 y 100 filas")
	void shouldNeverExceedTheLimit() throws Exception {
		this.wishlist.fill(this.ana, 99);
		String token = token(this.ana);
		List<Callable<EntityExchangeResult<String>>> calls = new ArrayList<>();
		for (int i = 0; i < THREADS; i++) {
			UUID product = published("Producto " + i);
			calls.add(() -> this.client.add(product, token));
		}

		List<EntityExchangeResult<String>> results = concurrently(calls);

		assertThat(statuses(results).stream().filter(status -> status == 204).count()).isEqualTo(1);
		assertThat(statuses(results).stream().filter(status -> status == 409).count()).isEqualTo(THREADS - 1);
		assertThat(this.wishlist.countItems(this.ana)).isEqualTo(100);
	}

	@Test
	@DisplayName("FR-011: dos reposiciones casi simultáneas de un producto agotado → un solo ajuste gana y cada cliente recibe un único aviso")
	void shouldGenerateASingleAlertPerCustomerOnConcurrentRestocks() throws Exception {
		UUID product = published("Agotado");
		this.inventory.stock(product, 0, 0);
		List<UUID> wishers = List.of(this.ana, this.wishlist.customer("bruno@example.com"),
				this.wishlist.customer("carla@example.com"));
		wishers.forEach(customer -> this.wishlist.item(customer, product, NOW));
		UUID admin = this.wishlist.admin("admin@example.com");
		String adminToken = this.tokens.token(admin.toString(), List.of("ADMIN"), this.wishlist.email(admin));
		Callable<EntityExchangeResult<String>> restock = () -> this.client.exchange(HttpMethod.POST,
				"/api/v1/admin/products/" + product + "/stock-movements", """
						{"delta":5,"reason":"RESTOCK","version":0}""", adminToken);

		List<EntityExchangeResult<String>> results = concurrently(List.of(restock, restock));
		this.wishlist.awaitReplenishmentsCompleted(NOW);

		assertThat(statuses(results)).containsExactlyInAnyOrder(201, 409);
		for (UUID customer : wishers) {
			assertThat(this.wishlist.alerts(customer)).hasSize(1);
		}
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

}
