package com.mangateca.api.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Invariantes del evento {@link StockAdjusted}. */
class StockAdjustedTests {

	private static final UUID PRODUCT = UUID.randomUUID();

	private static final UUID ADMIN = UUID.randomUUID();

	private static final Instant AT = Instant.parse("2026-11-12T10:00:00Z");

	@Test
	@DisplayName("Un evento válido conserva sus datos; la nota puede ser nula")
	void acceptsValidEvent() {
		StockAdjusted event = new StockAdjusted(PRODUCT, 5, 3, "LOSS", null, ADMIN, "a@b.c", AT);

		assertThat(event.previousQuantity()).isEqualTo(5);
		assertThat(event.newQuantity()).isEqualTo(3);
		assertThat(event.note()).isNull();
	}

	@Test
	@DisplayName("Producto, motivo, autor, correo o instante nulos → NullPointerException")
	void rejectsNullRequiredComponents() {
		assertThatNullPointerException()
			.isThrownBy(() -> new StockAdjusted(null, 5, 3, "LOSS", null, ADMIN, "a@b.c", AT));
		assertThatNullPointerException()
			.isThrownBy(() -> new StockAdjusted(PRODUCT, 5, 3, null, null, ADMIN, "a@b.c", AT));
		assertThatNullPointerException()
			.isThrownBy(() -> new StockAdjusted(PRODUCT, 5, 3, "LOSS", null, null, "a@b.c", AT));
		assertThatNullPointerException()
			.isThrownBy(() -> new StockAdjusted(PRODUCT, 5, 3, "LOSS", null, ADMIN, null, AT));
		assertThatNullPointerException()
			.isThrownBy(() -> new StockAdjusted(PRODUCT, 5, 3, "LOSS", null, ADMIN, "a@b.c", null));
	}

	@Test
	@DisplayName("Cantidad anterior igual a la nueva, motivo o correo en blanco → IllegalArgumentException")
	void rejectsEqualQuantitiesAndBlankText() {
		assertThatThrownBy(() -> new StockAdjusted(PRODUCT, 5, 5, "LOSS", null, ADMIN, "a@b.c", AT))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new StockAdjusted(PRODUCT, 5, 3, " ", null, ADMIN, "a@b.c", AT))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new StockAdjusted(PRODUCT, 5, 3, "LOSS", null, ADMIN, " ", AT))
			.isInstanceOf(IllegalArgumentException.class);
	}

}
