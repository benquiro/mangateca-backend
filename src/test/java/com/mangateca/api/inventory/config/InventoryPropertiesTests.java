package com.mangateca.api.inventory.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.DefaultValue;

class InventoryPropertiesTests {

	@Test
	@DisplayName("FR-013: el umbral configurado se conserva")
	void shouldKeepThreshold() {
		assertThat(new InventoryProperties(5).lowStockThreshold()).isEqualTo(5);
	}

	@Test
	@DisplayName("FR-013: el umbral 0 es válido")
	void shouldAcceptZero() {
		assertThat(new InventoryProperties(0).lowStockThreshold()).isZero();
	}

	@Test
	@DisplayName("FR-013: un umbral negativo se rechaza nombrando la propiedad")
	void shouldRejectNegativeThreshold() {
		assertThatThrownBy(() -> new InventoryProperties(-1)).isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("mangateca.inventory.low-stock-threshold");
	}

	@Test
	@DisplayName("FR-013: el umbral por defecto es 5")
	void shouldDefaultToFive() throws NoSuchMethodException {
		// @DefaultValue se declara en el componente pero Java solo la propaga al parámetro del constructor canónico.
		DefaultValue defaultValue = InventoryProperties.class.getDeclaredConstructor(int.class)
			.getParameters()[0]
			.getAnnotation(DefaultValue.class);

		assertThat(defaultValue).isNotNull();
		assertThat(defaultValue.value()).containsExactly("5");
	}

}
