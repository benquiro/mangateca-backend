package com.mangateca.api.order.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class ShippingAddressTests {

	private static final String RECIPIENT = "Ana Pérez";

	private static final String STREET = "Av. Siempre Viva 742";

	private static final String COMMUNE = "Providencia";

	private static final String REGION = "Metropolitana";

	private static final String PHONE = "+56911111111";

	@Test
	@DisplayName("FR-007: conserva los campos recortando espacios externos")
	void shouldTrimFields() {
		ShippingAddress address = new ShippingAddress(" Ana Pérez ", " Av. Siempre Viva 742 ", " Depto 5 ",
				" Providencia ", " Metropolitana ", " +56911111111 ");

		assertThat(address.recipient()).isEqualTo(RECIPIENT);
		assertThat(address.street()).isEqualTo(STREET);
		assertThat(address.additionalInfo()).isEqualTo("Depto 5");
		assertThat(address.commune()).isEqualTo(COMMUNE);
		assertThat(address.region()).isEqualTo(REGION);
		assertThat(address.phone()).isEqualTo(PHONE);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", "   " })
	@DisplayName("R13: el dato adicional nulo, vacío o en blanco queda nulo")
	void shouldNormalizeBlankAdditionalInfo(String additionalInfo) {
		ShippingAddress address = new ShippingAddress(RECIPIENT, STREET, additionalInfo, COMMUNE, REGION, PHONE);

		assertThat(address.additionalInfo()).isNull();
	}

	static Stream<Arguments> requiredFields() {
		return Stream.of(null, "", "   ")
			.flatMap(value -> Stream.<Function<String, ShippingAddress>>of(
					v -> new ShippingAddress(v, STREET, null, COMMUNE, REGION, PHONE),
					v -> new ShippingAddress(RECIPIENT, v, null, COMMUNE, REGION, PHONE),
					v -> new ShippingAddress(RECIPIENT, STREET, null, v, REGION, PHONE),
					v -> new ShippingAddress(RECIPIENT, STREET, null, COMMUNE, v, PHONE),
					v -> new ShippingAddress(RECIPIENT, STREET, null, COMMUNE, REGION, v))
				.map(factory -> Arguments.of(factory, value)));
	}

	@ParameterizedTest
	@MethodSource("requiredFields")
	@DisplayName("FR-007: cada campo obligatorio nulo, vacío o en blanco se rechaza")
	void shouldRejectMissingRequiredField(Function<String, ShippingAddress> factory, String value) {
		assertThatThrownBy(() -> factory.apply(value)).isInstanceOf(IllegalArgumentException.class);
	}

	static Stream<Arguments> maxLengths() {
		return Stream.of(
				Arguments.of((Function<String, ShippingAddress>) v -> new ShippingAddress(v, STREET, null, COMMUNE,
						REGION, PHONE), ShippingAddress.MAX_RECIPIENT),
				Arguments.of((Function<String, ShippingAddress>) v -> new ShippingAddress(RECIPIENT, v, null, COMMUNE,
						REGION, PHONE), ShippingAddress.MAX_STREET),
				Arguments.of((Function<String, ShippingAddress>) v -> new ShippingAddress(RECIPIENT, STREET, v,
						COMMUNE, REGION, PHONE), ShippingAddress.MAX_ADDITIONAL_INFO),
				Arguments.of((Function<String, ShippingAddress>) v -> new ShippingAddress(RECIPIENT, STREET, null, v,
						REGION, PHONE), ShippingAddress.MAX_COMMUNE),
				Arguments.of((Function<String, ShippingAddress>) v -> new ShippingAddress(RECIPIENT, STREET, null,
						COMMUNE, v, PHONE), ShippingAddress.MAX_REGION),
				Arguments.of((Function<String, ShippingAddress>) v -> new ShippingAddress(RECIPIENT, STREET, null,
						COMMUNE, REGION, v), ShippingAddress.MAX_PHONE));
	}

	@ParameterizedTest
	@MethodSource("maxLengths")
	@DisplayName("R13: el máximo exacto tras recortar se acepta y uno más se rechaza")
	void shouldEnforceMaxLengthAfterTrim(Function<String, ShippingAddress> factory, int max) {
		assertThat(factory.apply(" " + "a".repeat(max) + " ")).isNotNull();
		assertThatThrownBy(() -> factory.apply("a".repeat(max + 1))).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("R13: los máximos son recipient 100, street 150, additionalInfo 150, commune 80, region 80, phone 20")
	void shouldDeclareDocumentedMaxLengths() {
		assertThat(new int[] { ShippingAddress.MAX_RECIPIENT, ShippingAddress.MAX_STREET,
				ShippingAddress.MAX_ADDITIONAL_INFO, ShippingAddress.MAX_COMMUNE, ShippingAddress.MAX_REGION,
				ShippingAddress.MAX_PHONE })
			.containsExactly(100, 150, 150, 80, 80, 20);
	}

}
