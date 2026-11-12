package com.mangateca.api.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** FR-001 / FR-002: formato aceptado del identificador de correlacion. */
class CorrelationIdTests {

	private static final String UUID_V4 = "^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$";

	@ParameterizedTest
	@ValueSource(strings = { "abc-123_x.y", "A" })
	@DisplayName("FR-002: acepta valores con caracteres permitidos")
	void shouldAcceptValidValues(String value) {
		assertThat(CorrelationId.isValid(value)).isTrue();
		assertThat(CorrelationId.resolve(value)).isEqualTo(value);
	}

	@Test
	@DisplayName("FR-002: acepta 64 caracteres y rechaza 65")
	void shouldEnforceMaxLength() {
		assertThat(CorrelationId.isValid("a".repeat(64))).isTrue();
		assertThat(CorrelationId.isValid("a".repeat(65))).isFalse();
	}

	static Stream<String> invalidValues() {
		return Stream.of("", "has space", "a\rb", "a\nb", "a\tb", "a/b", "a%b", "a:b", "ñandú", "a\r\nfake");
	}

	@Test
	@DisplayName("FR-002: rechaza null")
	void shouldRejectNull() {
		assertThat(CorrelationId.isValid(null)).isFalse();
		assertThat(CorrelationId.resolve(null)).matches(UUID_V4);
	}

	@ParameterizedTest
	@MethodSource("invalidValues")
	@DisplayName("FR-002: rechaza vacíos, espacios, saltos de línea y caracteres fuera del conjunto")
	void shouldRejectInvalidValues(String value) {
		assertThat(CorrelationId.isValid(value)).isFalse();
		assertThat(CorrelationId.resolve(value)).isNotEqualTo(value).matches(UUID_V4);
	}

	@Test
	@DisplayName("FR-001: el valor generado es un UUID v4 y distinto en cada llamada")
	void shouldGenerateDistinctUuidV4() {
		String first = CorrelationId.generate();
		String second = CorrelationId.generate();

		assertThat(first).matches(UUID_V4);
		assertThat(second).matches(UUID_V4);
		assertThat(first).isNotEqualTo(second);
	}

}
