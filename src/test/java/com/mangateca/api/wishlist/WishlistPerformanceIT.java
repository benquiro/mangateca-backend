package com.mangateca.api.wishlist;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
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

/**
 * SC-005: con 1.000.000 de elementos de lista y 1.000.000 de avisos, la lista, los avisos y el recuento de un cliente
 * responden en menos de 1 s. SC-004: el ajuste que repone un producto deseado por 10.000 clientes cuesta como máximo
 * 200 ms más que el de uno sin interesados. SC-002: los 10.000 avisos existen en menos de 60 s. Los datos masivos se
 * insertan por SQL.
 */
@Tag("performance")
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class WishlistPerformanceIT {

	private static final Instant NOW = Instant.parse("2026-11-13T15:00:00Z");

	private static final int ROWS = 1_000_000;

	private static final int OTHER_CUSTOMERS = 20_000;

	private static final int WISHERS = 10_000;

	private static final int TARGET_PRODUCTS = 100;

	private static final int TARGET_ALERTS = 2_000;

	private static final int MEASURED_RESTOCKS = 5;

	private static final Duration READ_LIMIT = Duration.ofSeconds(1);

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

	private void cleanUp() {
		this.wishlist.clear();
		this.jdbc.sql("DELETE FROM wishlist_items").update();
		this.jdbc.sql("DELETE FROM restock_alerts").update();
		new CatalogTestData(this.jdbc).clear();
		// La BD se comparte entre IT: sin esto quedan estadísticas de 1.000.000 de filas que cambian los planes de otros IT.
		analyze();
	}

	@Test
	@DisplayName("SC-005 / SC-004 / SC-002: lecturas < 1 s con 1.000.000 de filas; reponer un producto deseado por 10.000 clientes cuesta ≤ 200 ms más y deja 10.000 avisos en < 60 s")
	void meetsThePerformanceTargets() {
		try {
			this.clock.set(NOW);
			this.client = new WishlistClient(this.restClient);
			cleanUp();
			UUID publisher = new CatalogTestData(this.jdbc).publisher("Editorial " + UUID.randomUUID());
			UUID target = this.wishlist.customer("perf-target@example.com");
			insertTargetProducts(publisher);
			insertBulkRows();
			insertTargetRows(target);
			analyze();
			assertReadsAreFast(target);
			assertRestockCost(publisher);
		}
		finally {
			cleanUp();
		}
	}

	private void assertReadsAreFast(UUID target) {
		String token = this.tokens.token(target.toString(), List.of("CUSTOMER"), this.wishlist.email(target));
		Map<String, String> routes = new LinkedHashMap<>();
		routes.put("lista, primera página", WishlistClient.ITEMS_URI);
		routes.put("lista, página intermedia", WishlistClient.ITEMS_URI + "?page=2&size=20");
		routes.put("avisos, primera página", WishlistClient.ALERTS_URI);
		routes.put("avisos, página intermedia", WishlistClient.ALERTS_URI + "?page=50&size=20");
		routes.put("recuento de avisos sin leer", WishlistClient.ALERTS_URI + "/unread-count");
		routes.forEach((label, uri) -> {
			this.client.exchange(HttpMethod.GET, uri, null, token); // calentamiento
			long start = System.nanoTime();
			EntityExchangeResult<String> result = this.client.exchange(HttpMethod.GET, uri, null, token);
			Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

			assertThat(result.getStatus().value()).as(label).isEqualTo(200);
			assertThat(elapsed).as(label + " tardó " + elapsed.toMillis() + " ms").isLessThan(READ_LIMIT);
		});
		assertThat(plan("SELECT * FROM wishlist_items WHERE customer_id = '" + target + "'"
				+ " ORDER BY added_at DESC, product_id DESC LIMIT 20")).contains("wishlist_items_customer_added_idx");
		assertThat(plan("SELECT * FROM restock_alerts WHERE customer_id = '" + target + "'"
				+ " ORDER BY created_at DESC, id DESC LIMIT 20")).contains("restock_alerts_customer_created_idx");
	}

	private void assertRestockCost(UUID publisher) {
		CatalogTestData catalog = new CatalogTestData(this.jdbc);
		InventoryTestData inventory = new InventoryTestData(this.jdbc);
		UUID quiet = catalog.product("Sin interesados", publisher).status(PublicationStatus.PUBLISHED).insert();
		UUID wished = catalog.product("Deseado", publisher).status(PublicationStatus.PUBLISHED).insert();
		inventory.stock(quiet, 0, 0);
		inventory.stock(wished, 0, 0);
		this.jdbc.sql("""
				INSERT INTO wishlist_items (customer_id, product_id, added_at)
				SELECT CAST(md5('perf-wisher-' || n) AS uuid), :product, now() FROM generate_series(1, :wishers) AS n
				""").param("product", wished).param("wishers", WISHERS).update();
		UUID admin = this.wishlist.admin("perf-admin@example.com");
		String adminToken = this.tokens.token(admin.toString(), List.of("ADMIN"), this.wishlist.email(admin));
		cycle(quiet, 0, adminToken, false); // calentamiento

		long quietMedian = medianMillis(quiet, 2, adminToken, false);
		long wishedMedian = medianMillis(wished, 0, adminToken, true);

		assertThat(wishedMedian).as("mediana con interesados %d ms vs sin interesados %d ms", wishedMedian, quietMedian)
			.isLessThanOrEqualTo(quietMedian + 200);
		assertThat(this.jdbc.sql("SELECT count(*) FROM restock_alerts WHERE product_id = :p AND stock_version = 1")
			.param("p", wished)
			.query(Long.class)
			.single()).isEqualTo(WISHERS);
	}

	/** Mediana (ms) de {@value #MEASURED_RESTOCKS} reposiciones desde 0; entre cada una, una pérdida hasta 0 sin medir. */
	private long medianMillis(UUID product, long firstVersion, String adminToken, boolean checkAlerts) {
		List<Long> samples = new ArrayList<>();
		long version = firstVersion;
		for (int i = 0; i < MEASURED_RESTOCKS; i++) {
			long start = System.nanoTime();
			EntityExchangeResult<String> restock = adjust(product, 5, "RESTOCK", version, adminToken);
			samples.add(Duration.ofNanos(System.nanoTime() - start).toMillis());
			assertThat(restock.getStatus().value()).isEqualTo(201);
			if (checkAlerts && i == 0) {
				long awaitStart = System.nanoTime();
				this.wishlist.awaitReplenishmentsCompleted(NOW);
				assertThat(Duration.ofNanos(System.nanoTime() - awaitStart)).isLessThan(Duration.ofSeconds(60));
			}
			else {
				this.wishlist.awaitReplenishmentsCompleted(NOW);
			}
			assertThat(adjust(product, -5, "LOSS", version + 1, adminToken).getStatus().value()).isEqualTo(201);
			version += 2;
		}
		return samples.stream().sorted().toList().get(MEASURED_RESTOCKS / 2);
	}

	private void cycle(UUID product, long version, String adminToken, boolean unused) {
		assertThat(adjust(product, 5, "RESTOCK", version, adminToken).getStatus().value()).isEqualTo(201);
		this.wishlist.awaitReplenishmentsCompleted(NOW);
		assertThat(adjust(product, -5, "LOSS", version + 1, adminToken).getStatus().value()).isEqualTo(201);
	}

	private EntityExchangeResult<String> adjust(UUID product, int delta, String reason, long version, String token) {
		return this.client.exchange(HttpMethod.POST, "/api/v1/admin/products/" + product + "/stock-movements",
				"""
						{"delta":%d,"reason":"%s","version":%d}""".formatted(delta, reason, version), token);
	}

	private String plan(String sql) {
		return String.join("\n", this.jdbc.sql("EXPLAIN " + sql).query(String.class).list());
	}

	private void analyze() {
		for (String table : List.of("wishlist_items", "restock_alerts", "products", "users")) {
			this.jdbc.sql("ANALYZE " + table).update();
		}
	}

	/** Los productos reales del cliente medido: sus elementos y avisos se leen contra el catálogo. */
	private void insertTargetProducts(UUID publisher) {
		this.jdbc.sql("""
				INSERT INTO products (id, type, status, title, synopsis, price, isbn, language, page_count,
				  publication_date, cover_url, publisher_id, series_id, volume_number, created_at, updated_at,
				  first_published_at)
				SELECT CAST(md5('perf-tp-' || n) AS uuid), 'MANGA', 'PUBLISHED', 'Producto perf ' || n,
				  'Sinopsis de prueba', 9990, NULL, 'es', 192, DATE '2024-01-15', 'https://covers.example/cover.jpg',
				  :publisher, NULL, NULL, TIMESTAMPTZ '2025-01-01 00:00:00+00', TIMESTAMPTZ '2025-01-01 00:00:00+00',
				  TIMESTAMPTZ '2025-01-01 00:00:00+00'
				FROM generate_series(1, :products) AS n
				""").param("publisher", publisher).param("products", TARGET_PRODUCTS).update();
	}

	/** 1.000.000 de elementos y 1.000.000 de avisos repartidos entre 20.000 clientes (50 de cada por cliente). */
	private void insertBulkRows() {
		this.jdbc.sql("""
				INSERT INTO wishlist_items (customer_id, product_id, added_at)
				SELECT CAST(md5('perf-cust-' || (n % :customers)) AS uuid), CAST(md5('perf-prod-' || n) AS uuid),
				  now() - n * interval '1 second'
				FROM generate_series(1, :rows) AS n
				""").param("customers", OTHER_CUSTOMERS).param("rows", ROWS).update();
		this.jdbc.sql("""
				INSERT INTO restock_alerts (id, customer_id, product_id, stock_version, created_at, read)
				SELECT CAST(md5('perf-alert-' || n) AS uuid), CAST(md5('perf-cust-' || (n % :customers)) AS uuid),
				  CAST(md5('perf-prod-' || n) AS uuid), 1 + n / :customers, now() - n * interval '1 second', n % 2 = 0
				FROM generate_series(1, :rows) AS n
				""").param("customers", OTHER_CUSTOMERS).param("rows", ROWS).update();
	}

	/** 100 elementos (el máximo) y 2.000 avisos del cliente medido, contra sus productos reales. */
	private void insertTargetRows(UUID target) {
		this.jdbc.sql("""
				INSERT INTO wishlist_items (customer_id, product_id, added_at)
				SELECT :target, CAST(md5('perf-tp-' || n) AS uuid), now() - n * interval '1 minute'
				FROM generate_series(1, :products) AS n
				""").param("target", target).param("products", TARGET_PRODUCTS).update();
		this.jdbc.sql("""
				INSERT INTO restock_alerts (id, customer_id, product_id, stock_version, created_at, read)
				SELECT gen_random_uuid(), :target, CAST(md5('perf-tp-' || (1 + n % :products)) AS uuid),
				  1 + n / :products, now() - n * interval '1 minute', n % 2 = 0
				FROM generate_series(0, :alerts - 1) AS n
				""").param("target", target).param("products", TARGET_PRODUCTS).param("alerts", TARGET_ALERTS).update();
	}

}
