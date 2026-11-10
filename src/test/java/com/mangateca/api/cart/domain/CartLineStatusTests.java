package com.mangateca.api.cart.domain;

import static com.mangateca.api.cart.domain.CartLineStatus.AVAILABLE;
import static com.mangateca.api.cart.domain.CartLineStatus.INSUFFICIENT_STOCK;
import static com.mangateca.api.cart.domain.CartLineStatus.OUT_OF_STOCK;
import static com.mangateca.api.cart.domain.CartLineStatus.UNAVAILABLE;
import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.catalog.ProductStatus;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class CartLineStatusTests {

	static Stream<Arguments> cases() {
		return Stream.of(
				Arguments.of(ProductStatus.PUBLISHED, 5, 2, AVAILABLE),
				Arguments.of(ProductStatus.PUBLISHED, 2, 2, AVAILABLE),
				Arguments.of(ProductStatus.PUBLISHED, 1, 2, INSUFFICIENT_STOCK),
				Arguments.of(ProductStatus.PUBLISHED, 0, 2, OUT_OF_STOCK),
				Arguments.of(ProductStatus.UNPUBLISHED, 5, 2, UNAVAILABLE),
				Arguments.of(ProductStatus.UNPUBLISHED, 0, 2, UNAVAILABLE),
				Arguments.of(ProductStatus.DRAFT, 5, 2, UNAVAILABLE),
				Arguments.of(null, 5, 2, UNAVAILABLE),
				Arguments.of(null, 0, 2, UNAVAILABLE));
	}

	@ParameterizedTest(name = "{0}, stock {1}, cantidad {2} -> {3}")
	@MethodSource("cases")
	void derivesStatusFromPublicationAndStock(@Nullable ProductStatus status, int stock, int quantity,
			CartLineStatus expected) {
		assertThat(CartLineStatus.of(status, stock, quantity)).isEqualTo(expected);
	}

}
