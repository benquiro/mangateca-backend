package com.mangateca.api.order.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class OrderStatusTests {

	private static final Set<String> ALLOWED = Set.of("PENDING_PAYMENT>PAID", "PENDING_PAYMENT>CANCELLED",
			"PAID>SHIPPED", "SHIPPED>DELIVERED");

	static Stream<Arguments> allPairs() {
		return Stream.of(OrderStatus.values())
			.flatMap(from -> Stream.of(OrderStatus.values())
				.map(to -> Arguments.of(from, to, ALLOWED.contains(from + ">" + to))));
	}

	@ParameterizedTest(name = "{0} → {1}: {2}")
	@MethodSource("allPairs")
	void shouldAllowOnlyDocumentedTransitions(OrderStatus from, OrderStatus to, boolean expected) {
		assertThat(from.canTransitionTo(to)).isEqualTo(expected);
	}

}
