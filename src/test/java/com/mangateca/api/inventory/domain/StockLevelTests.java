package com.mangateca.api.inventory.domain;

import static org.assertj.core.api.Assertions.assertThat;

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

	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-03-01T12:00:00Z"), ZoneOffset.UTC);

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
		StockLevel stock = StockLevel.initial(UUID.randomUUID(), CLOCK.instant());
		// Sin ajuste en esta fase (llega en US2): se fija la cantidad directamente, sin Spring ni BD.
		ReflectionTestUtils.setField(stock, "quantity", quantity);

		assertThat(stock.isLow(threshold)).isEqualTo(low);
	}

	@Test
	@DisplayName("Clarify 4: el ajuste máximo es 100 000 unidades")
	void shouldExposeMaxAdjustment() {
		assertThat(StockLevel.MAX_ADJUSTMENT).isEqualTo(100_000);
	}

}
