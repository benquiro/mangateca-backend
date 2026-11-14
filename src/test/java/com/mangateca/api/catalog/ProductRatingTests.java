package com.mangateca.api.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ProductRatingTests {

	@Test
	@DisplayName("of: cuenta, promedio con un decimal y distribución completa de 1 a 5")
	void summarizesCounts() {
		ProductRating rating = ProductRating.of(Map.of(5, 1L, 4, 2L));

		assertThat(rating.count()).isEqualTo(3);
		assertThat(rating.average()).isEqualByComparingTo("4.3");
		assertThat(rating.average().scale()).isEqualTo(1);
		assertThat(rating.distribution()).containsExactlyInAnyOrderEntriesOf(
				Map.of(1, 0L, 2, 0L, 3, 0L, 4, 2L, 5, 1L));
	}

	@Test
	@DisplayName("of: el promedio se redondea a un decimal con la mitad hacia arriba")
	void roundsHalfUp() {
		assertThat(ProductRating.of(Map.of(5, 1L, 4, 3L)).average()).isEqualByComparingTo("4.3");
		assertThat(ProductRating.of(Map.of(5, 1L, 2, 3L)).average()).isEqualByComparingTo("2.8");
		assertThat(ProductRating.of(Map.of(4, 1L, 5, 1L)).average()).isEqualByComparingTo("4.5");
		assertThat(ProductRating.of(Map.of(5, 1L, 3, 2L)).average()).isEqualByComparingTo("3.7");

		BigDecimal five = ProductRating.of(Map.of(5, 5L)).average();
		assertThat(five).isEqualByComparingTo("5.0");
		assertThat(five.scale()).isEqualTo(1);
	}

	@Test
	@DisplayName("empty y of vacío: sin reseñas, sin promedio y las cinco claves en 0")
	void emptyRating() {
		for (ProductRating rating : new ProductRating[] { ProductRating.empty(), ProductRating.of(Map.of()) }) {
			assertThat(rating.count()).isZero();
			assertThat(rating.average()).isNull();
			assertThat(rating.distribution()).containsExactlyInAnyOrderEntriesOf(
					Map.of(1, 0L, 2, 0L, 3, 0L, 4, 0L, 5, 0L));
		}
	}

	@Test
	@DisplayName("of: una clave fuera de 1..5 se rechaza")
	void rejectsStarsOutOfRange() {
		assertThatThrownBy(() -> ProductRating.of(Map.of(0, 1L))).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> ProductRating.of(Map.of(6, 1L))).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("el constructor canónico rechaza conteos negativos, total distinto de la suma o claves distintas de 1..5")
	void canonicalConstructorValidatesInvariants() {
		Map<Integer, Long> valid = Map.of(1, 0L, 2, 0L, 3, 0L, 4, 1L, 5, 0L);

		assertThat(new ProductRating(1, new BigDecimal("4.0"), valid).count()).isEqualTo(1);
		assertThatThrownBy(() -> new ProductRating(2, new BigDecimal("4.0"), valid))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new ProductRating(-1, null, Map.of(1, -1L, 2, 0L, 3, 0L, 4, 0L, 5, 0L)))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new ProductRating(1, new BigDecimal("4.0"), Map.of(4, 1L)))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new ProductRating(1, new BigDecimal("4.0"),
				Map.of(0, 0L, 1, 0L, 2, 0L, 3, 0L, 4, 1L, 5, 0L)))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("distribution es inmutable")
	void distributionIsImmutable() {
		Map<Integer, Long> distribution = ProductRating.of(Map.of(5, 1L)).distribution();

		assertThatThrownBy(() -> distribution.put(5, 99L)).isInstanceOf(UnsupportedOperationException.class);
	}

}
