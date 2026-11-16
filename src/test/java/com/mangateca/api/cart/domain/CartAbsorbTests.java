package com.mangateca.api.cart.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.mangateca.api.cart.domain.MergeResult.AdjustedLine;
import com.mangateca.api.cart.domain.MergeResult.Reason;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** US7 / FR-018: fusión de un carrito de invitado en el del cliente (research R12). */
class CartAbsorbTests {

	private static final Instant NOW = Instant.parse("2026-11-16T10:00:00Z");

	private static final UUID A = UUID.randomUUID();

	private static final UUID B = UUID.randomUUID();

	private final Cart customer = Cart.forCustomer(UUID.randomUUID(), NOW.minusSeconds(3600));

	private final Cart guest = Cart.forGuest("a".repeat(64), NOW.minusSeconds(60));

	@Test
	void sumsQuantitiesPerProductAndKeepsTheOtherLines() {
		customer.add(A, 2, 10, NOW.minusSeconds(3600));
		guest.add(A, 1, 10, NOW.minusSeconds(60));
		guest.add(B, 1, 10, NOW.minusSeconds(60));

		MergeResult result = customer.absorb(guest, Map.of(A, 10, B, 10), NOW);

		assertThat(customer.getItems()).extracting(CartItem::getProductId, CartItem::getQuantity)
			.containsExactly(tuple(A, 3), tuple(B, 1));
		assertThat(result.adjustedLines()).isEmpty();
		assertThat(customer.getUpdatedAt()).isEqualTo(NOW);
	}

	@Test
	void clampsToTheLineMaximumAndReportsIt() {
		customer.add(A, 8, 20, NOW.minusSeconds(3600));
		guest.add(A, 4, 20, NOW.minusSeconds(60));

		MergeResult result = customer.absorb(guest, Map.of(A, 20), NOW);

		assertThat(customer.getItems()).extracting(CartItem::getQuantity).containsExactly(10);
		assertThat(result.adjustedLines()).containsExactly(new AdjustedLine(A, 12, 10, Reason.LINE_MAXIMUM));
	}

	@Test
	void clampsToTheCurrentStockAndReportsIt() {
		customer.add(A, 2, 10, NOW.minusSeconds(3600));
		guest.add(A, 4, 10, NOW.minusSeconds(60));

		MergeResult result = customer.absorb(guest, Map.of(A, 5), NOW);

		assertThat(customer.getItems()).extracting(CartItem::getQuantity).containsExactly(5);
		assertThat(result.adjustedLines()).containsExactly(new AdjustedLine(A, 6, 5, Reason.STOCK));
	}

	@Test
	void neverLowersWhatTheCustomerAlreadyHad() {
		customer.add(A, 6, 10, NOW.minusSeconds(3600));
		guest.add(A, 1, 10, NOW.minusSeconds(60));

		MergeResult result = customer.absorb(guest, Map.of(A, 3), NOW);

		assertThat(customer.getItems()).extracting(CartItem::getQuantity).containsExactly(6);
		assertThat(result.adjustedLines()).containsExactly(new AdjustedLine(A, 7, 6, Reason.STOCK));
	}

	@Test
	void skipsSoldOutOrUnpublishedProducts() {
		guest.add(A, 2, 10, NOW.minusSeconds(60));
		guest.add(B, 1, 10, NOW.minusSeconds(60));

		MergeResult result = customer.absorb(guest, Map.of(A, 0), NOW);

		assertThat(customer.getItems()).isEmpty();
		assertThat(result.adjustedLines()).containsExactly(new AdjustedLine(A, 2, 0, Reason.UNAVAILABLE),
				new AdjustedLine(B, 1, 0, Reason.UNAVAILABLE));
	}

	@Test
	void keepsTheCustomerLineWhenTheGuestUnitsAreUnavailable() {
		customer.add(A, 2, 10, NOW.minusSeconds(3600));
		guest.add(A, 1, 10, NOW.minusSeconds(60));

		MergeResult result = customer.absorb(guest, Map.of(), NOW);

		assertThat(customer.getItems()).extracting(CartItem::getQuantity).containsExactly(2);
		assertThat(result.adjustedLines()).containsExactly(new AdjustedLine(A, 3, 2, Reason.UNAVAILABLE));
	}

	@Test
	void skipsNewLinesBeyondTheLineLimitButStillSumsExistingOnes() {
		UUID[] existing = IntStream.range(0, Cart.MAX_LINES).mapToObj(i -> UUID.randomUUID()).toArray(UUID[]::new);
		for (UUID id : existing) {
			customer.add(id, 1, 10, NOW.minusSeconds(3600));
		}
		guest.add(B, 1, 10, NOW.minusSeconds(60));
		guest.add(existing[0], 2, 10, NOW.minusSeconds(60));

		MergeResult result = customer.absorb(guest, Map.of(B, 10, existing[0], 10), NOW);

		assertThat(customer.getItems()).hasSize(Cart.MAX_LINES);
		assertThat(customer.getItems().get(0).getQuantity()).isEqualTo(3);
		assertThat(result.adjustedLines()).containsExactly(new AdjustedLine(B, 1, 0, Reason.CART_FULL));
	}

	@Test
	void doesNotModifyTheGuestCart() {
		guest.add(A, 2, 10, NOW.minusSeconds(60));

		customer.absorb(guest, Map.of(A, 10), NOW);

		assertThat(guest.getItems()).extracting(CartItem::getQuantity).containsExactly(2);
		assertThat(guest.getLastActivityAt()).isEqualTo(NOW.minusSeconds(60));
	}

	@Test
	void guestCartExpiresAfterThirtyDaysWithoutWrites() {
		Cart expired = Cart.forGuest("b".repeat(64), NOW.minus(Cart.GUEST_TTL));
		Cart alive = Cart.forGuest("c".repeat(64), NOW.minus(Cart.GUEST_TTL).plusSeconds(1));

		assertThat(expired.isExpiredAt(NOW)).isTrue();
		assertThat(alive.isExpiredAt(NOW)).isFalse();
		assertThat(customer.isExpiredAt(NOW.plus(Cart.GUEST_TTL.multipliedBy(10)))).isFalse();
	}

}
