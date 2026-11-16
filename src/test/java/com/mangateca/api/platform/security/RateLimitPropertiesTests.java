package com.mangateca.api.platform.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * FR-002 / data-model RateLimitProperties: cada cuota es al menos 1; un valor invalido impide arrancar.
 */
class RateLimitPropertiesTests {

	@ParameterizedTest
	@ValueSource(ints = { 0, -1 })
	@DisplayName("FR-002: una cuota de autenticación menor que 1 falla nombrando la propiedad")
	void shouldRejectAuthQuotaBelowOne(int value) {
		assertThatIllegalArgumentException().isThrownBy(() -> new RateLimitProperties(value, 120, 10, 20, 5, 5))
			.withMessageContaining("mangateca.rate-limit.auth-requests-per-minute");
	}

	@Test
	@DisplayName("FR-002: una cuota general menor que 1 falla nombrando la propiedad")
	void shouldRejectGeneralQuotaBelowOne() {
		assertThatIllegalArgumentException().isThrownBy(() -> new RateLimitProperties(10, 0, 10, 20, 5, 5))
			.withMessageContaining("mangateca.rate-limit.general-requests-per-minute");
	}

	@Test
	@DisplayName("012 R11: la cuota de recuperación por hora menor que 1 falla nombrando la propiedad")
	void shouldRejectRecoveryQuotaBelowOne() {
		assertThatIllegalArgumentException().isThrownBy(() -> new RateLimitProperties(10, 120, 0, 20, 5, 5))
			.withMessageContaining("mangateca.rate-limit.password-recovery-requests-per-hour");
	}

	@Test
	@DisplayName("FR-002: la cuota mínima válida es 1 por minuto")
	void shouldAcceptOneRequestPerMinute() {
		RateLimitProperties properties = new RateLimitProperties(1, 1, 10, 20, 5, 5);

		assertThat(properties.limitFor(Quota.AUTH)).isEqualTo(1);
		assertThat(properties.limitFor(Quota.GENERAL)).isEqualTo(1);
		assertThat(new RateLimitProperties(1, 1, 7, 20, 5, 5).limitFor(Quota.PASSWORD_RECOVERY)).isEqualTo(7);
	}

}
