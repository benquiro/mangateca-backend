package com.mangateca.api.order.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** FR-011, edge cases «guía con espacios», «caracteres no admitidos». */
class TrackingNumberTests {

	@Test
	@DisplayName("Recorta espacios exteriores y conserva guiones, letras y dígitos")
	void trimsAndAcceptsValidValues() {
		assertThat(new TrackingNumber(" 99123456789 ").value()).isEqualTo("99123456789");
		assertThat(new TrackingNumber("AB12").value()).isEqualTo("AB12");
		assertThat(new TrackingNumber("AB-12").value()).isEqualTo("AB-12");
		String forty = "A".repeat(40);
		assertThat(new TrackingNumber(forty).value()).isEqualTo(forty);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "   ", "abc", "99 12", "99/12", "<b>1234" })
	@DisplayName("Rechaza vacío, solo espacios, longitud < 4 y caracteres fuera de [A-Za-z0-9-]")
	void rejectsInvalidTrackingNumbers(String raw) {
		assertThatIllegalArgumentException().isThrownBy(() -> new TrackingNumber(raw));
	}

	@Test
	@DisplayName("Rechaza longitud > 40 tras recortar")
	void rejectsTooLongTrackingNumber() {
		String fortyOne = "A".repeat(41);
		assertThatIllegalArgumentException().isThrownBy(() -> new TrackingNumber(fortyOne));
	}

}
