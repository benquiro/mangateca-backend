package com.mangateca.api.wishlist.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Invariantes de {@link WishlistItem}: argumentos obligatorios y capacidad de 100 (FR-004). */
class WishlistItemTests {

	private static final UUID CUSTOMER = UUID.randomUUID();

	private static final UUID PRODUCT = UUID.randomUUID();

	private static final Instant AT = Instant.parse("2026-11-13T15:00:00Z");

	@Test
	@DisplayName("create conserva cliente, producto e instante")
	void createKeepsItsValues() {
		WishlistItem item = WishlistItem.create(CUSTOMER, PRODUCT, AT);

		assertThat(item.getId()).isEqualTo(new WishlistItemId(CUSTOMER, PRODUCT));
		assertThat(item.getId().customerId()).isEqualTo(CUSTOMER);
		assertThat(item.getId().productId()).isEqualTo(PRODUCT);
		assertThat(item.getAddedAt()).isEqualTo(AT);
	}

	@Test
	@DisplayName("create con cualquier argumento nulo → NullPointerException")
	void createRejectsNullArguments() {
		assertThatNullPointerException().isThrownBy(() -> WishlistItem.create(null, PRODUCT, AT));
		assertThatNullPointerException().isThrownBy(() -> WishlistItem.create(CUSTOMER, null, AT));
		assertThatNullPointerException().isThrownBy(() -> WishlistItem.create(CUSTOMER, PRODUCT, null));
	}

	@Test
	@DisplayName("El máximo es 100 y checkCapacity(99) no lanza")
	void checkCapacityAcceptsBelowTheLimit() {
		assertThat(WishlistItem.MAX_ITEMS).isEqualTo(100);
		assertThatCode(() -> WishlistItem.checkCapacity(0)).doesNotThrowAnyException();
		assertThatCode(() -> WishlistItem.checkCapacity(99)).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("checkCapacity(100) y checkCapacity(150) lanzan WishlistFullException")
	void checkCapacityRejectsAtOrAboveTheLimit() {
		assertThatThrownBy(() -> WishlistItem.checkCapacity(100)).isInstanceOf(WishlistFullException.class);
		assertThatThrownBy(() -> WishlistItem.checkCapacity(150)).isInstanceOf(WishlistFullException.class);
	}

}
