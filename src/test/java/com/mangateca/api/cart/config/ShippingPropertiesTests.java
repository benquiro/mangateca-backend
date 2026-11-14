package com.mangateca.api.cart.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** FR-001 / Assumptions / quickstart §14: validación al arrancar de {@code mangateca.shipping.*}. */
class ShippingPropertiesTests {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withUserConfiguration(ShippingConfiguration.class);

	@Test
	@DisplayName("Sin propiedades usa los valores por defecto flatRate=3990 y freeThreshold=50000")
	void usesDefaultValues() {
		this.runner.run(context -> {
			assertThat(context).hasNotFailed();
			ShippingProperties props = context.getBean(ShippingProperties.class);
			assertThat(props.flatRate()).isEqualByComparingTo("3990");
			assertThat(props.freeThreshold()).isEqualByComparingTo("50000");
		});
	}

	@ParameterizedTest
	@ValueSource(strings = { "0", "100000" })
	@DisplayName("flat-rate acepta los extremos 0 y 100000")
	void acceptsFlatRateBounds(String flatRate) {
		this.runner.withPropertyValues("mangateca.shipping.flat-rate=" + flatRate)
			.run(context -> {
				assertThat(context).hasNotFailed();
				assertThat(context.getBean(ShippingProperties.class).flatRate())
					.isEqualByComparingTo(new BigDecimal(flatRate));
			});
	}

	@ParameterizedTest
	@ValueSource(strings = { "-1", "100001", "3990.5" })
	@DisplayName("flat-rate fuera de rango o con decimales impide arrancar con BindValidationException")
	void rejectsInvalidFlatRate(String flatRate) {
		this.runner.withPropertyValues("mangateca.shipping.flat-rate=" + flatRate)
			.run(context -> {
				assertThat(context).hasFailed();
				assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(BindValidationException.class);
			});
	}

	@ParameterizedTest
	@ValueSource(strings = { "0", "-5", "50000.5" })
	@DisplayName("free-threshold no positivo o con decimales impide arrancar con BindValidationException")
	void rejectsInvalidFreeThreshold(String freeThreshold) {
		this.runner.withPropertyValues("mangateca.shipping.free-threshold=" + freeThreshold)
			.run(context -> {
				assertThat(context).hasFailed();
				assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(BindValidationException.class);
			});
	}

}
