package com.mangateca.api.inventory.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

class StockLevelTests {

	private static final Instant CREATED = Instant.parse("2026-03-01T12:00:00Z");

	private static final Clock CLOCK = Clock.fixed(CREATED, ZoneOffset.UTC);

	private static final Clock LATER = Clock.fixed(CREATED.plusSeconds(60), ZoneOffset.UTC);

	private static final AdminRef ADMIN = new AdminRef(UUID.randomUUID(), "admin@example.com");

	@Test
	@DisplayName("FR-001: el stock inicial es 0, versión 0 y la fecha dada")
	void shouldCreateInitialStock() {
		UUID productId = UUID.randomUUID();

		StockLevel stock = StockLevel.initial(productId, CLOCK.instant());

		assertThat(stock.getProductId()).isEqualTo(productId);
		assertThat(stock.getQuantity()).isZero();
		assertThat(stock.getVersion()).isZero();
		assertThat(stock.getUpdatedAt()).isEqualTo(CLOCK.instant());
	}

	@ParameterizedTest(name = "umbral {0}, cantidad {1} → bajo {2}")
	@CsvSource({ "5, 0, true", "5, 5, true", "5, 6, false", "0, 0, true", "0, 1, false" })
	@DisplayName("FR-013: el stock es bajo cuando la cantidad es menor o igual que el umbral")
	void shouldDetectLowStock(int threshold, int quantity, boolean low) {
		StockLevel stock = stockWith(quantity);

		assertThat(stock.isLow(threshold)).isEqualTo(low);
	}

	@Test
	@DisplayName("Clarify 4: el ajuste máximo es 100 000 unidades")
	void shouldExposeMaxAdjustment() {
		assertThat(StockLevel.MAX_ADJUSTMENT).isEqualTo(100_000);
	}

	@Test
	@DisplayName("FR-004 / FR-010: reponer 10 sobre 0 deja 10 y registra el movimiento completo")
	void shouldRestockAndRecordMovement() {
		UUID productId = UUID.randomUUID();
		StockLevel stock = StockLevel.initial(productId, CREATED);

		StockMovement movement = stock.adjust(AdjustmentReason.RESTOCK, 10, "Llegada", ADMIN, LATER);

		assertThat(stock.getQuantity()).isEqualTo(10);
		assertThat(stock.getUpdatedAt()).isEqualTo(LATER.instant());
		assertThat(movement.getProductId()).isEqualTo(productId);
		assertThat(movement.getDelta()).isEqualTo(10);
		assertThat(movement.getQuantityAfter()).isEqualTo(10);
		assertThat(movement.getStockVersion()).isEqualTo(stock.getVersion() + 1);
		assertThat(movement.getReason()).isEqualTo(AdjustmentReason.RESTOCK);
		assertThat(movement.getNote()).isEqualTo("Llegada");
		assertThat(movement.getAdminId()).isEqualTo(ADMIN.id());
		assertThat(movement.getAdminEmail()).isEqualTo(ADMIN.email());
		assertThat(movement.getCreatedAt()).isEqualTo(LATER.instant());
	}

	@ParameterizedTest(name = "CORRECTION {0} sobre 10 → {1}")
	@CsvSource({ "4, 14", "-4, 6", "-10, 0" })
	@DisplayName("FR-005: una corrección suma o resta y puede dejar el stock en 0")
	void shouldApplyCorrection(int delta, int expected) {
		StockLevel stock = stockWith(10);

		StockMovement movement = stock.adjust(AdjustmentReason.CORRECTION, delta, null, ADMIN, LATER);

		assertThat(stock.getQuantity()).isEqualTo(expected);
		assertThat(movement.getQuantityAfter()).isEqualTo(expected);
	}

	@Test
	@DisplayName("FR-006: una pérdida mayor que el stock se rechaza sin cambiar nada")
	void shouldRejectInsufficientStock() {
		StockLevel stock = stockWith(2);

		assertThatThrownBy(() -> stock.adjust(AdjustmentReason.LOSS, -3, null, ADMIN, LATER))
			.isInstanceOf(InsufficientStockException.class);
		assertUnchanged(stock, 2);
	}

	@ParameterizedTest(name = "{0} {1}")
	@CsvSource({ "CORRECTION, 0", "RESTOCK, 100001", "CORRECTION, -100001", "RESTOCK, -3", "LOSS, 3" })
	@DisplayName("FR-004 / FR-005: delta 0, fuera de ±100 000 o de signo incompatible se rechaza sin cambiar nada")
	void shouldRejectInvalidDelta(AdjustmentReason reason, int delta) {
		StockLevel stock = stockWith(200_000);

		assertThatThrownBy(() -> stock.adjust(reason, delta, null, ADMIN, LATER))
			.isInstanceOf(IllegalArgumentException.class);
		assertUnchanged(stock, 200_000);
	}

	@ParameterizedTest(name = "{0} {1}")
	@CsvSource({ "RESTOCK, 100000, 200000", "LOSS, -100000, 0" })
	@DisplayName("Clarify 4: los ajustes de exactamente ±100 000 se aceptan")
	void shouldAcceptLimitAdjustments(AdjustmentReason reason, int delta, int expected) {
		StockLevel stock = stockWith(100_000);

		stock.adjust(reason, delta, null, ADMIN, LATER);

		assertThat(stock.getQuantity()).isEqualTo(expected);
	}

	@Test
	@DisplayName("FR-001: un ajuste que desbordaría el entero del stock se rechaza sin cambiar nada")
	void shouldRejectAdjustmentOverflowingQuantity() {
		StockLevel stock = stockWith(Integer.MAX_VALUE - 5);

		assertThatThrownBy(() -> stock.adjust(AdjustmentReason.RESTOCK, 6, null, ADMIN, LATER))
			.isInstanceOf(IllegalArgumentException.class)
			.isNotInstanceOf(ArithmeticException.class);
		assertUnchanged(stock, Integer.MAX_VALUE - 5);

		stock.adjust(AdjustmentReason.RESTOCK, 5, null, ADMIN, LATER);
		assertThat(stock.getQuantity()).isEqualTo(Integer.MAX_VALUE);
	}

	private static void assertUnchanged(StockLevel stock, int quantity) {
		assertThat(stock.getQuantity()).isEqualTo(quantity);
		assertThat(stock.getUpdatedAt()).isEqualTo(CREATED);
	}

	/** Stock con la cantidad dada, fijada directamente sin Spring ni BD. */
	private static StockLevel stockWith(int quantity) {
		StockLevel stock = StockLevel.initial(UUID.randomUUID(), CREATED);
		ReflectionTestUtils.setField(stock, "quantity", quantity);
		return stock;
	}

}
