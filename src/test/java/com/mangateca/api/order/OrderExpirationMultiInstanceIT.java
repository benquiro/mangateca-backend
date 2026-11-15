package com.mangateca.api.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.scheduling.OrderExpirationJob;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.review.support.ReviewTestData;
import com.mangateca.api.support.TwoInstances;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.json.JsonMapper;

/**
 * Expiracion de pedidos con dos instancias concurrentes (T024, US2-4, FR-020, SC-005).
 */
class OrderExpirationMultiInstanceIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	@TempDir
	Path tempDir;

	@Test
	@DisplayName("US2-4: pedido vencido con A y B corriendo expireDue() a la vez → una expiracion, una liberacion y un evento")
	void shouldExpireOverdueOrderOnceAcrossTwoInstances() throws Exception {
		try (TwoInstances two = TwoInstances.launch(this.tempDir,
				Map.of("mangateca.orders.expiration.enabled", "true"));
				ExecutorService executor = Executors.newFixedThreadPool(2)) {

			JdbcClient jdbc = two.a().getBean(JdbcClient.class);
			CatalogTestData catalog = new CatalogTestData(jdbc);
			InventoryTestData inventory = new InventoryTestData(jdbc);
			CartTestData carts = new CartTestData(jdbc);
			OrderTestData orders = new OrderTestData(jdbc);
			ReviewTestData users = new ReviewTestData(jdbc);
			orders.clear();
			carts.clear();
			catalog.clear();
			users.clear();

			UUID publisher = catalog.publisher("Editorial Expira");
			UUID author = catalog.author("Autor Expira");
			UUID genre = catalog.genre("Accion");
			UUID productId = catalog.product("Tomo Vencido", publisher)
				.price(1000L)
				.authors(author)
				.genres(genre)
				.insert();
			inventory.stock(productId, 2, 0L);

			UUID customerId = users.customer("Cliente Expira");
			String token = two.token(customerId.toString(), List.of("CUSTOMER"), users.email(customerId));
			carts.line(carts.cart(customerId), productId, 2, 1);

			RestTestClient restClient = RestTestClient.bindToServer().baseUrl(two.baseUrlA()).build();
			EntityExchangeResult<String> placed = new OrderClient(restClient).place(1000L * 2 + 3990L,
					OrderClient.validAddress(), token);
			assertThat(placed.getStatus().value()).isEqualTo(201);
			UUID orderId = UUID.fromString(MAPPER.readTree(placed.getResponseBody()).path("id").asString());
			assertThat(quantityOf(inventory, productId)).isZero();

			// Vencer la orden en BD respetando el CHECK payment_deadline > created_at
			jdbc.sql("UPDATE orders SET created_at = now() - interval '2 hours', payment_deadline = now() - interval '1 hour' WHERE id = :id")
				.param("id", orderId)
				.update();

			OrderExpirationJob jobA = two.a().getBean(OrderExpirationJob.class);
			OrderExpirationJob jobB = two.b().getBean(OrderExpirationJob.class);

			CyclicBarrier barrier = new CyclicBarrier(2);
			Future<Void> fA = executor.submit((Callable<Void>) () -> {
				barrier.await();
				jobA.expireDue();
				return null;
			});
			Future<Void> fB = executor.submit((Callable<Void>) () -> {
				barrier.await();
				jobB.expireDue();
				return null;
			});
			fA.get();
			fB.get();

			assertThat(orders.status(orderId)).isEqualTo("CANCELLED");
			assertThat(orders.cancellationReason(orderId)).isEqualTo("EXPIRED");
			assertThat(quantityOf(inventory, productId)).isEqualTo(2);
			assertThat(orders.movements(productId, "RELEASE")).hasSize(1);

			double cancelledMetric = two.a()
				.getBean(io.micrometer.core.instrument.MeterRegistry.class)
				.get("mangateca.orders.cancelled")
				.tag("reason", "expired")
				.counter()
				.count()
					+ two.b()
						.getBean(io.micrometer.core.instrument.MeterRegistry.class)
						.get("mangateca.orders.cancelled")
						.tag("reason", "expired")
						.counter()
						.count();
			assertThat(cancelledMetric).isEqualTo(1.0);

			await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
				List<String> eventIds = jdbc.sql("""
						SELECT id::text FROM event_publication
						WHERE event_type LIKE '%StockReplenished%' AND serialized_event LIKE :productId
						""")
					.param("productId", "%" + productId + "%")
					.query(String.class)
					.list();
				assertThat(eventIds).hasSize(1);
			});
		}
	}

	private static int quantityOf(InventoryTestData inventory, UUID productId) {
		return ((Number) inventory.findStock(productId).orElseThrow().get("quantity")).intValue();
	}

}
