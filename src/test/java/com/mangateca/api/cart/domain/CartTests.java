package com.mangateca.api.cart.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.mangateca.api.cart.domain.CartRuleViolation.CartFull;
import com.mangateca.api.cart.domain.CartRuleViolation.InsufficientStock;
import com.mangateca.api.cart.domain.CartRuleViolation.LineNotFound;
import com.mangateca.api.cart.domain.CartRuleViolation.LineQuantityExceeded;
import com.mangateca.api.cart.domain.CartRuleViolation.OutOfStock;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CartTests {

	private static final Clock OPENED = Clock.fixed(Instant.parse("2026-11-10T10:00:00Z"), ZoneOffset.UTC);

	private static final Clock LATER = Clock.offset(OPENED, Duration.ofHours(1));

	private static final UUID P1 = UUID.randomUUID();

	private static final UUID P2 = UUID.randomUUID();

	private static final UUID P3 = UUID.randomUUID();

	private final Cart cart = Cart.forCustomer(UUID.randomUUID(), OPENED.instant());

	private static List<Object> state(Cart cart) {
		return cart.getItems().stream().map(i -> (Object) List.of(i.getProductId(), i.getQuantity(), i.getPosition())).toList();
	}

	private Cart fullCart() {
		IntStream.range(0, Cart.MAX_LINES).forEach(i -> cart.add(UUID.randomUUID(), 1, 5, OPENED.instant()));
		return cart;
	}

	@Nested
	class Add {

		@Test
		void appendsNewLineWithNextPositionAndAddedAt() {
			cart.add(P1, 2, 5, OPENED.instant());
			cart.add(P2, 1, 5, LATER.instant());

			assertThat(cart.getItems()).extracting(CartItem::getProductId, CartItem::getQuantity,
					CartItem::getPosition, CartItem::getAddedAt)
				.containsExactly(tuple(P1, 2, 1, OPENED.instant()), tuple(P2, 1, 2, LATER.instant()));
			assertThat(cart.getUpdatedAt()).isEqualTo(LATER.instant());
		}

		@Test
		void sumsOverExistingLineWithoutNewLine() {
			cart.add(P1, 2, 5, OPENED.instant());
			cart.add(P1, 1, 5, LATER.instant());

			assertThat(cart.getItems()).extracting(CartItem::getQuantity, CartItem::getAddedAt)
				.containsExactly(tuple(3, OPENED.instant()));
		}

		@Test
		void rejectsResultingQuantityAboveTenEvenWithStock() {
			cart.add(P1, 8, 20, OPENED.instant());
			List<Object> before = state(cart);

			assertThatThrownBy(() -> cart.add(P1, 3, 20, LATER.instant())).isInstanceOf(LineQuantityExceeded.class);
			assertThat(state(cart)).isEqualTo(before);
			assertThat(cart.getUpdatedAt()).isEqualTo(OPENED.instant());
		}

		@ParameterizedTest
		@CsvSource({ "0", "-1", "11" })
		void rejectsQuantityOutsideRange(int quantity) {
			assertThatThrownBy(() -> cart.add(P1, quantity, 20, OPENED.instant()))
				.isInstanceOf(LineQuantityExceeded.class);
			assertThat(cart.getItems()).isEmpty();
		}

		@Test
		void rejectsOutOfStock() {
			assertThatThrownBy(() -> cart.add(P1, 1, 0, OPENED.instant())).isInstanceOf(OutOfStock.class);
			assertThat(cart.getItems()).isEmpty();
		}

		@Test
		void rejectsResultingQuantityAboveStock() {
			cart.add(P1, 2, 3, OPENED.instant());

			assertThatThrownBy(() -> cart.add(P1, 2, 3, LATER.instant())).isInstanceOf(InsufficientStock.class);
			assertThat(cart.getItems()).extracting(CartItem::getQuantity).containsExactly(2);
		}

		@Test
		void rejectsNewLineWhenCartIsFull() {
			fullCart();
			List<Object> before = state(cart);

			assertThatThrownBy(() -> cart.add(P1, 1, 5, LATER.instant())).isInstanceOf(CartFull.class);
			assertThat(state(cart)).isEqualTo(before);
		}

		@Test
		void acceptsMoreUnitsOfExistingLineWhenCartIsFull() {
			fullCart();
			UUID existing = cart.getItems().getFirst().getProductId();

			cart.add(existing, 1, 5, LATER.instant());

			assertThat(cart.getItems()).hasSize(Cart.MAX_LINES);
			assertThat(cart.getItems().getFirst().getQuantity()).isEqualTo(2);
		}

		@Test
		void checksLineQuantityBeforeStock() {
			assertThatThrownBy(() -> cart.add(P1, 11, 0, OPENED.instant())).isInstanceOf(LineQuantityExceeded.class);
		}

		@Test
		void checksStockBeforeCartFull() {
			fullCart();

			assertThatThrownBy(() -> cart.add(P1, 1, 0, LATER.instant())).isInstanceOf(OutOfStock.class);
			assertThatThrownBy(() -> cart.add(P1, 3, 2, LATER.instant())).isInstanceOf(InsufficientStock.class);
		}

	}

	@Nested
	class ChangeQuantity {

		@Test
		void rejectsMissingLine() {
			assertThatThrownBy(() -> cart.changeQuantity(P1, 2, 5, OPENED.instant())).isInstanceOf(LineNotFound.class);
		}

		@Test
		void setsAbsoluteQuantity() {
			cart.add(P1, 2, 5, OPENED.instant());

			cart.changeQuantity(P1, 4, 5, LATER.instant());

			assertThat(cart.getItems()).extracting(CartItem::getQuantity).containsExactly(4);
			assertThat(cart.getUpdatedAt()).isEqualTo(LATER.instant());
		}

		@Test
		void rejectsIncreaseWhenOutOfStock() {
			cart.add(P1, 1, 5, OPENED.instant());

			assertThatThrownBy(() -> cart.changeQuantity(P1, 2, 0, LATER.instant())).isInstanceOf(OutOfStock.class);
			assertThatThrownBy(() -> cart.changeQuantity(P1, 1, 0, LATER.instant())).isInstanceOf(OutOfStock.class);
			assertThat(cart.getItems()).extracting(CartItem::getQuantity).containsExactly(1);
		}

		@Test
		void rejectsQuantityAboveStockWhenNotReducing() {
			cart.add(P1, 2, 5, OPENED.instant());

			assertThatThrownBy(() -> cart.changeQuantity(P1, 5, 3, LATER.instant()))
				.isInstanceOf(InsufficientStock.class);
			assertThatThrownBy(() -> cart.changeQuantity(P1, 2, 1, LATER.instant()))
				.isInstanceOf(InsufficientStock.class);
			assertThat(cart.getItems()).extracting(CartItem::getQuantity).containsExactly(2);
		}

		@ParameterizedTest
		@CsvSource({ "2", "3" })
		void acceptsReductionEvenAboveStock(int quantity) {
			cart.add(P1, 4, 5, OPENED.instant());

			cart.changeQuantity(P1, quantity, 2, LATER.instant());

			assertThat(cart.getItems()).extracting(CartItem::getQuantity).containsExactly(quantity);
		}

		@ParameterizedTest
		@CsvSource({ "0", "11" })
		void rejectsQuantityOutsideRange(int quantity) {
			cart.add(P1, 2, 20, OPENED.instant());

			assertThatThrownBy(() -> cart.changeQuantity(P1, quantity, 20, LATER.instant()))
				.isInstanceOf(LineQuantityExceeded.class);
			assertThat(cart.getItems()).extracting(CartItem::getQuantity).containsExactly(2);
		}

	}

	@Nested
	class Remove {

		@Test
		void removesLineAndDoesNotFillItsPosition() {
			cart.add(P1, 1, 5, OPENED.instant());
			cart.add(P2, 1, 5, OPENED.instant());
			cart.add(P3, 1, 5, OPENED.instant());

			cart.remove(P2, LATER.instant());
			UUID p4 = UUID.randomUUID();
			cart.add(p4, 1, 5, LATER.instant());

			assertThat(cart.getItems()).extracting(CartItem::getProductId, CartItem::getPosition)
				.containsExactly(tuple(P1, 1), tuple(P3, 3), tuple(p4, 4));
		}

		@Test
		void reusesPositionOfRemovedLastLineAndKeepsNewLineAtTheEnd() {
			cart.add(P1, 1, 5, OPENED.instant());
			cart.add(P2, 1, 5, OPENED.instant());

			cart.remove(P2, LATER.instant());
			cart.add(P3, 1, 5, LATER.instant());

			assertThat(cart.getItems()).extracting(CartItem::getProductId, CartItem::getPosition)
				.containsExactly(tuple(P1, 1), tuple(P3, 2));
		}

		@Test
		void rejectsMissingLine() {
			cart.add(P1, 1, 5, OPENED.instant());

			assertThatThrownBy(() -> cart.remove(P2, LATER.instant())).isInstanceOf(LineNotFound.class);
			assertThat(cart.getItems()).hasSize(1);
		}

	}

	@Nested
	class Clear {

		@Test
		void emptiesCart() {
			cart.add(P1, 1, 5, OPENED.instant());
			cart.add(P2, 1, 5, OPENED.instant());

			cart.clear(LATER.instant());

			assertThat(cart.getItems()).isEmpty();
			assertThat(cart.getUpdatedAt()).isEqualTo(LATER.instant());
		}

		@Test
		void acceptsEmptyCart() {
			cart.clear(LATER.instant());

			assertThat(cart.getItems()).isEmpty();
			assertThat(cart.getUpdatedAt()).isEqualTo(OPENED.instant());
		}

	}

}
