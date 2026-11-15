package com.mangateca.api.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.support.TransactionTemplate;

import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.application.StockAdjustmentCommand;
import com.mangateca.api.inventory.application.StockAdjustmentService;
import com.mangateca.api.inventory.domain.AdjustmentReason;
import com.mangateca.api.inventory.domain.AdminRef;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.application.lifecycle.OrderCancellationService;
import com.mangateca.api.order.application.lifecycle.OrderExpirationService;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;

/**
 * FR-009 / FR-010 / research R3: {@link StockReplenished} se publica cuando el stock pasa de 0 a ≥ 1 por un ajuste o por
 * la liberación de una orden, y nunca en una reserva ni si el stock no estaba en 0.
 */
@Import({ TestcontainersConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest
@RecordApplicationEvents
class StockReplenishedIT {

	private static final Instant NOW = Instant.parse("2026-11-13T15:00:00Z");

	private static final AdminRef ADMIN = new AdminRef(UUID.randomUUID(), "admin@example.com");

	@Autowired
	private ApplicationEvents events;

	@Autowired
	private StockAdjustmentService adjustments;

	@Autowired
	private InventoryReservations reservations;

	@Autowired
	private OrderCancellationService cancellation;

	@Autowired
	private OrderExpirationService expiration;

	@Autowired
	private TransactionTemplate transaction;

	@Autowired
	private MutableClock clock;

	@Autowired
	private JdbcClient jdbc;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private OrderTestData orders;

	private UUID publisher;

	@BeforeEach
	void setUp() {
		this.clock.set(NOW);
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		this.orders = new OrderTestData(this.jdbc);
		clearAll();
		this.publisher = this.catalog.publisher("Editorial " + UUID.randomUUID());
	}

	@AfterEach
	void tearDown() {
		clearAll();
	}

	private void clearAll() {
		this.orders.clear();
		this.catalog.clear();
	}

	private UUID product(int quantity, long version) {
		UUID id = this.catalog.product("P " + UUID.randomUUID(), this.publisher)
			.status(PublicationStatus.PUBLISHED)
			.insert();
		this.inventory.stock(id, quantity, version);
		return id;
	}

	private List<StockReplenished> replenishments() {
		return this.events.stream(StockReplenished.class).toList();
	}

	private StockAdjustmentCommand adjust(UUID product, int delta, AdjustmentReason reason, long version) {
		return new StockAdjustmentCommand(product, delta, reason, null, version, ADMIN);
	}

	@Test
	@WithMockUser(roles = "ADMIN")
	@DisplayName("FR-009: RESTOCK +5 desde 0 publica StockReplenished con la versión posterior y el instante del movimiento, y el StockAdjusted de siempre")
	void shouldPublishWhenAdjustmentLeavesZero() {
		UUID product = product(0, 0);

		this.adjustments.adjust(adjust(product, 5, AdjustmentReason.RESTOCK, 0));

		assertThat(replenishments()).singleElement().satisfies(event -> {
			assertThat(event.productId()).isEqualTo(product);
			assertThat(event.stockVersion()).isEqualTo(1L);
			assertThat(event.occurredAt()).isEqualTo(NOW);
		});
		assertThat(this.events.stream(StockAdjusted.class).toList()).singleElement()
			.satisfies(event -> assertThat(event.previousQuantity()).isZero());
	}

	@Test
	@WithMockUser(roles = "ADMIN")
	@DisplayName("FR-010: RESTOCK desde 3 o LOSS hasta 0 no publican StockReplenished")
	void shouldNotPublishWhenStockWasNotZero() {
		UUID product = product(3, 1);

		this.adjustments.adjust(adjust(product, 5, AdjustmentReason.RESTOCK, 1));
		this.adjustments.adjust(adjust(product, -8, AdjustmentReason.LOSS, 2));

		assertThat(replenishments()).isEmpty();
		assertThat(this.events.stream(StockAdjusted.class).count()).isEqualTo(2);
	}

	@Test
	@WithMockUser(roles = "CUSTOMER")
	@DisplayName("US3-2: cancelar una orden reservada publica un StockReplenished por producto que estaba en 0 y ninguno para los que tenían stock")
	void shouldPublishOnCancellationForProductsThatWereZero() {
		UUID soldOut = product(0, 1);
		UUID inStock = product(4, 1);
		UUID customer = UUID.randomUUID();
		UUID order = this.orders.order(customer, "c@example.com", OrderStatus.PENDING_PAYMENT, NOW,
				Map.of(soldOut, 2, inStock, 1), Map.of(soldOut, 1000L, inStock, 1000L));

		this.cancellation.cancel(customer, order);

		assertThat(replenishments()).singleElement().satisfies(event -> {
			assertThat(event.productId()).isEqualTo(soldOut);
			assertThat(event.stockVersion()).isEqualTo(2L);
			assertThat(event.occurredAt()).isEqualTo(NOW);
		});
	}

	@Test
	@DisplayName("US3-2: expirar una orden impaga publica un StockReplenished por producto que estaba en 0")
	void shouldPublishOnExpiration() {
		UUID soldOut = product(0, 1);
		UUID inStock = product(4, 1);
		this.orders.order(UUID.randomUUID(), "c@example.com", OrderStatus.PENDING_PAYMENT, NOW,
				Map.of(soldOut, 2, inStock, 1), Map.of(soldOut, 1000L, inStock, 1000L));
		this.clock.advance(Duration.ofMinutes(31));

		int expired = this.expiration.expireDue();

		assertThat(expired).isEqualTo(1);
		assertThat(replenishments()).singleElement().satisfies(event -> {
			assertThat(event.productId()).isEqualTo(soldOut);
			assertThat(event.occurredAt()).isEqualTo(NOW.plus(Duration.ofMinutes(31)));
		});
	}

	@Test
	@DisplayName("FR-010: reservar stock nunca publica StockReplenished")
	void shouldNotPublishOnReserve() {
		UUID product = product(3, 1);

		this.transaction.executeWithoutResult(status -> this.reservations.reserve(UUID.randomUUID(), Map.of(product, 3)));

		assertThat(replenishments()).isEmpty();
	}

}
