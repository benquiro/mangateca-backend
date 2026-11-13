package com.mangateca.api.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Invariantes del evento {@link StockReplenished}. */
class StockReplenishedTests {

	private static final UUID PRODUCT = UUID.randomUUID();

	private static final Instant AT = Instant.parse("2026-11-13T15:00:00Z");

	@Test
	@DisplayName("Un evento válido conserva sus datos")
	void acceptsValidEvent() {
		StockReplenished event = new StockReplenished(PRODUCT, 3L, AT);

		assertThat(event.productId()).isEqualTo(PRODUCT);
		assertThat(event.stockVersion()).isEqualTo(3L);
		assertThat(event.occurredAt()).isEqualTo(AT);
	}

	@Test
	@DisplayName("Producto o instante nulos → NullPointerException")
	void rejectsNullComponents() {
		assertThatNullPointerException().isThrownBy(() -> new StockReplenished(null, 1L, AT));
		assertThatNullPointerException().isThrownBy(() -> new StockReplenished(PRODUCT, 1L, null));
	}

	@Test
	@DisplayName("Versión 0 o negativa → IllegalArgumentException")
	void rejectsNonPositiveVersion() {
		assertThatThrownBy(() -> new StockReplenished(PRODUCT, 0L, AT)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new StockReplenished(PRODUCT, -1L, AT)).isInstanceOf(IllegalArgumentException.class);
	}

}
