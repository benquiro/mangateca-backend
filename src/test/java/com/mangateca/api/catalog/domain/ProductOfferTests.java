package com.mangateca.api.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.mangateca.api.catalog.Money;

/** US5 / FR-012, FR-014, FR-014a: invariantes de la oferta, periodo semiabierto y precio efectivo. */
class ProductOfferTests {

	private static final Instant START = Instant.parse("2026-03-01T10:00:00Z");

	private static final Instant END = Instant.parse("2026-03-10T10:00:00Z");

	private static ProductOffer offer(long sale, long previous, Instant starts, Instant ends) {
		return ProductOffer.create(UUID.randomUUID(), Money.clp(sale), Money.clp(previous), starts, ends,
				START.minusSeconds(60));
	}

	@Test
	@DisplayName("FR-012: previousPrice igual o menor que salePrice lanza excepción")
	void shouldRejectPreviousPriceNotGreaterThanSalePrice() {
		assertThatThrownBy(() -> offer(1000, 1000, START, END)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> offer(1000, 900, START, END)).isInstanceOf(IllegalArgumentException.class);
		assertThat(offer(1000, 1001, START, END).getPreviousPrice()).isEqualTo(Money.clp(1001));
	}

	@Test
	@DisplayName("FR-012: endsAt igual o anterior a startsAt lanza excepción")
	void shouldRejectEndNotAfterStart() {
		assertThatThrownBy(() -> offer(900, 1000, START, START)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> offer(900, 1000, END, START)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("FR-014: el periodo es semiabierto [startsAt, endsAt): vigente en startsAt, no en endsAt")
	void shouldBeActiveFromStartUntilEndExclusive() {
		ProductOffer offer = offer(900, 1000, START, END);

		assertThat(offer.isActiveAt(START.minusMillis(1))).isFalse();
		assertThat(offer.isActiveAt(START)).isTrue();
		assertThat(offer.isActiveAt(END.minusMillis(1))).isTrue();
		assertThat(offer.isActiveAt(END)).isFalse();
	}

	@Test
	@DisplayName("update revalida las invariantes y reemplaza los valores")
	void shouldRevalidateOnUpdate() {
		ProductOffer offer = offer(900, 1000, START, END);

		offer.update(Money.clp(800), Money.clp(1000), START, END.plusSeconds(60), END);

		assertThat(offer.getSalePrice()).isEqualTo(Money.clp(800));
		assertThat(offer.getEndsAt()).isEqualTo(END.plusSeconds(60));
		assertThatThrownBy(() -> offer.update(Money.clp(1000), Money.clp(1000), START, END, END))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("FR-014a: el precio efectivo es salePrice con una oferta vigente y price en otro caso")
	void shouldResolveEffectivePrice() {
		Money price = Money.clp(1000);
		OfferWindow current = offer(900, 1000, START, END).window();
		OfferWindow future = offer(500, 1000, END, END.plusSeconds(3600)).window();

		assertThat(OfferWindow.effectivePrice(price, List.of(current, future), START.plusSeconds(1)))
			.isEqualTo(Money.clp(900));
		assertThat(OfferWindow.effectivePrice(price, List.of(current, future), END)).isEqualTo(Money.clp(500));
		assertThat(OfferWindow.effectivePrice(price, List.of(current, future), START.minusSeconds(1)))
			.isEqualTo(price);
		assertThat(OfferWindow.effectivePrice(price, List.of(), START)).isEqualTo(price);
		assertThat(OfferWindow.active(List.of(current, future), END.plusSeconds(7200))).isEmpty();
	}

}
