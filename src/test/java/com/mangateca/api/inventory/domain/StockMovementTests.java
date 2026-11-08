package com.mangateca.api.inventory.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class StockMovementTests {

	private static final Instant CREATED = Instant.parse("2026-03-01T12:00:00Z");

	private static final Clock CLOCK = Clock.fixed(CREATED.plusSeconds(60), ZoneOffset.UTC);

	private static final AdminRef ADMIN = new AdminRef(UUID.randomUUID(), "admin@example.com");

	@Test
	@DisplayName("FR-010: la nota se guarda sin espacios externos")
	void shouldStripNote() {
		assertThat(restock("  Caja dañada  ").getNote()).isEqualTo("Caja dañada");
	}

	@ParameterizedTest(name = "nota \"{0}\" → null")
	@NullSource
	@ValueSource(strings = { "", "   " })
	@DisplayName("FR-010: una nota ausente o en blanco se guarda como nula")
	void shouldStoreBlankNoteAsNull(@Nullable String note) {
		assertThat(restock(note).getNote()).isNull();
	}

	@Test
	@DisplayName("Edge Cases: una nota de 500 caracteres tras recortar se acepta aunque con espacios supere 500")
	void shouldAcceptNoteOf500AfterStrip() {
		String note = "a".repeat(500);

		assertThat(restock("   " + note + "   ").getNote()).isEqualTo(note);
	}

	@Test
	@DisplayName("Edge Cases: una nota de 501 caracteres tras recortar se rechaza y el stock no cambia")
	void shouldRejectNoteOver500() {
		StockLevel stock = StockLevel.initial(UUID.randomUUID(), CREATED);

		assertThatThrownBy(() -> stock.adjust(AdjustmentReason.RESTOCK, 1, "a".repeat(501), ADMIN, CLOCK))
			.isInstanceOf(IllegalArgumentException.class);
		assertThat(stock.getQuantity()).isZero();
		assertThat(stock.getUpdatedAt()).isEqualTo(CREATED);
	}

	@Test
	@DisplayName("FR-010: cada movimiento tiene un id propio")
	void shouldAssignDistinctIds() {
		StockMovement first = restock(null);
		StockMovement second = restock(null);

		assertThat(first.getId()).isNotNull();
		assertThat(second.getId()).isNotNull().isNotEqualTo(first.getId());
	}

	@Test
	@DisplayName("FR-010: la nota admite como máximo 500 caracteres")
	void shouldExposeMaxNoteLength() {
		assertThat(StockMovement.MAX_NOTE_LENGTH).isEqualTo(500);
	}

	private static StockMovement restock(@Nullable String note) {
		return StockLevel.initial(UUID.randomUUID(), CREATED).adjust(AdjustmentReason.RESTOCK, 1, note, ADMIN, CLOCK);
	}

}
