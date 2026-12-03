package com.mangateca.api.order;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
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
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestData;

/**
 * SC-003: cada informe responde en menos de 2 s con 100.000 órdenes repartidas en 1.096 días y 10.000 productos
 * publicados. Los datos se insertan por SQL; los totales de cada orden no coinciden con sus líneas porque ningún
 * informe los cruza.
 */
@Tag("performance")
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class AdminReportPerformanceIT {

	private static final int ORDERS = 100_000;

	private static final int PRODUCTS = 10_000;

	private static final Duration LIMIT = Duration.ofSeconds(2);

	private static final ZoneId SANTIAGO = ZoneId.of("America/Santiago");

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;


	@AfterEach
	void cleanUp() {
		new OrderTestData(this.jdbc).clear();
		new CatalogTestData(this.jdbc).clear();
		// La BD se comparte entre IT: sin esto quedan estadísticas de 100.000 filas que cambian los planes de otros IT.
		analyzeTables();
	}

	@Test
	@DisplayName("SC-003: con 100.000 órdenes y 10.000 productos, cada informe tarda menos de 2 s")
	void everyReportRespondsInUnderTwoSeconds() {
		new OrderTestData(this.jdbc).clear();
		CatalogTestData catalog = new CatalogTestData(this.jdbc);
		catalog.clear();
		insertProducts(catalog.publisher("Editorial " + UUID.randomUUID()));
		insertOrders();
		analyzeTables();
		OrderClient client = new OrderClient(this.restClient);
		String token = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "perf@mangateca.example");
		LocalDate today = LocalDate.now(SANTIAGO);
		Map<String, String[]> reports = new LinkedHashMap<>();
		reports.put("ventas DAY 366 días", new String[] { "sales", "groupBy=DAY&from=" + today.minusDays(365) });
		reports.put("ventas MONTH 1.096 días", new String[] { "sales", "groupBy=MONTH&from=" + today.minusDays(1095) });
		reports.put("ventas WEEK 1.096 días", new String[] { "sales", "groupBy=WEEK&from=" + today.minusDays(1095) });
		reports.put("más vendidos 1.096 días", new String[] { "best-sellers",
				"limit=50&from=" + today.minusDays(1095) });
		reports.put("pendientes", new String[] { "pending-orders", "" });
		reports.put("stock bajo", new String[] { "low-stock-products", "" });

		reports.forEach((label, route) -> {
			client.report(route[0], route[1], token); // calentamiento
			long start = System.nanoTime();
			EntityExchangeResult<String> result = client.report(route[0], route[1], token);
			Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

			assertThat(result.getStatus().value()).as(label).isEqualTo(200);
			assertThat(elapsed).as(label + " tardó " + elapsed.toMillis() + " ms").isLessThan(LIMIT);
		});
	}

	private void analyzeTables() {
		for (String table : List.of("orders", "order_status_changes", "order_lines", "products", "stock_levels")) {
			this.jdbc.sql("ANALYZE " + table).update();
		}
	}

	private void insertProducts(UUID publisher) {
		this.jdbc.sql("""
				INSERT INTO products (id, type, status, title, synopsis, price, isbn, language, page_count,
				  publication_date, cover_url, publisher_id, series_id, volume_number, created_at, updated_at,
				  first_published_at)
				SELECT CAST(md5('perf-product-' || n) AS uuid), 'MANGA', 'PUBLISHED', 'Producto perf ' || n,
				  'Sinopsis de prueba', 9990, NULL, 'es', 192, DATE '2024-01-15', 'https://covers.example/cover.jpg',
				  :publisher, NULL, NULL, TIMESTAMPTZ '2025-01-01 00:00:00+00', TIMESTAMPTZ '2025-01-01 00:00:00+00',
				  TIMESTAMPTZ '2025-01-01 00:00:00+00'
				FROM generate_series(1, :products) AS n
				""").param("publisher", publisher).param("products", PRODUCTS).update();
		this.jdbc.sql("""
				INSERT INTO stock_levels (product_id, quantity, version, updated_at)
				SELECT CAST(md5('perf-product-' || n) AS uuid), n % 12, 1, now()
				FROM generate_series(1, :products) AS n
				""").param("products", PRODUCTS).update();
	}

	/**
	 * Estado por {@code g % 5}: 0 pendiente de pago, 1 pagada, 2 enviada, 3 entregada y 4 cancelada sin pago. El pago
	 * ocurre a {@code now() - g * 947 s} (≈ 1.096 días en total); la creación, 5 minutos antes.
	 */
	private void insertOrders() {
		this.jdbc.sql("""
				INSERT INTO orders (id, customer_id, customer_email, status, cancellation_reason, total,
				  total_quantity, ship_recipient, ship_street, ship_additional_info, ship_commune, ship_region,
				  ship_phone, created_at, payment_deadline, updated_at)
				SELECT CAST(md5('perf-order-' || g) AS uuid), CAST(md5('perf-customer-' || (g % 500)) AS uuid),
				  'perf@example.com',
				  CASE g % 5 WHEN 0 THEN 'PENDING_PAYMENT' WHEN 1 THEN 'PAID' WHEN 2 THEN 'SHIPPED'
				    WHEN 3 THEN 'DELIVERED' ELSE 'CANCELLED' END,
				  CASE WHEN g % 5 = 4 THEN 'CUSTOMER' END,
				  3000 * (1 + g % 4), 1 + g % 5, 'Ana Pérez', 'Av. Siempre Viva 742', NULL, 'Providencia',
				  'Metropolitana', '+56911111111',
				  now() - g * interval '947 seconds' - interval '5 minutes',
				  now() - g * interval '947 seconds' + interval '25 minutes',
				  now() - g * interval '947 seconds'
				FROM generate_series(1, :orders) AS g
				""").param("orders", ORDERS).update();
		this.jdbc.sql("""
				INSERT INTO order_lines (id, order_id, position, product_id, title, unit_price, quantity, subtotal)
				SELECT gen_random_uuid(), CAST(md5('perf-order-' || g) AS uuid), p,
				  CAST(md5('perf-product-' || (1 + (g * 7 + p) % :products)) AS uuid),
				  'Producto perf ' || (1 + (g * 7 + p) % :products),
				  1000 + (g % 20) * 500, 1 + (g + p) % 3, (1000 + (g % 20) * 500) * (1 + (g + p) % 3)
				FROM generate_series(1, :orders) AS g
				JOIN generate_series(1, 3) AS p ON p <= 1 + g % 3
				""").param("orders", ORDERS).param("products", PRODUCTS).update();
		this.jdbc.sql("""
				INSERT INTO order_status_changes (id, order_id, sequence, status, cancellation_reason, changed_at)
				SELECT gen_random_uuid(), o.id, 1, 'PENDING_PAYMENT', NULL, o.created_at FROM orders o
				UNION ALL
				SELECT gen_random_uuid(), o.id, 2, 'PAID', NULL, o.created_at + interval '5 minutes' FROM orders o
				  WHERE o.status IN ('PAID', 'SHIPPED', 'DELIVERED')
				UNION ALL
				SELECT gen_random_uuid(), o.id, 3, 'SHIPPED', NULL, o.created_at + interval '1 day' FROM orders o
				  WHERE o.status IN ('SHIPPED', 'DELIVERED')
				UNION ALL
				SELECT gen_random_uuid(), o.id, 4, 'DELIVERED', NULL, o.created_at + interval '2 days' FROM orders o
				  WHERE o.status = 'DELIVERED'
				UNION ALL
				SELECT gen_random_uuid(), o.id, 2, 'CANCELLED', 'CUSTOMER', o.created_at + interval '10 minutes'
				  FROM orders o WHERE o.status = 'CANCELLED'
				""").update();
	}

}
