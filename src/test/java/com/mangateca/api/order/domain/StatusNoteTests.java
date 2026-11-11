package com.mangateca.api.order.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class StatusNoteTests {

	@Test
	@DisplayName("Edge Cases: recorta los espacios al inicio y al final")
	void shouldStripNote() {
		assertThat(new StatusNote("  Pedido fraudulento  ").value()).isEqualTo("Pedido fraudulento");
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "   " })
	@DisplayName("FR-003: vacía o solo espacios se rechaza")
	void shouldRejectBlankNote(String value) {
		assertThatThrownBy(() -> new StatusNote(value)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("FR-003: más de 500 caracteres tras recortar se rechaza")
	void shouldRejectTooLongNote() {
		assertThatThrownBy(() -> new StatusNote("x".repeat(501))).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new StatusNote(" " + "x".repeat(501) + " "))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("FR-003: 1 y 500 caracteres tras recortar son válidos")
	void shouldAcceptBoundaryLengths() {
		assertThat(new StatusNote("x").value()).isEqualTo("x");
		assertThat(new StatusNote("  " + "x".repeat(500) + "  ").value()).hasSize(500);
	}

}
