package com.mangateca.api.order.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SalesSeriesTests {

	private static final ZoneId ZONE = ZoneId.of("America/Santiago");

	private static LocalDate date(int month, int day) {
		return LocalDate.of(2026, month, day);
	}

	private static SalesBucketRow row(int bucket, long amount, long orders, long units) {
		return new SalesBucketRow(bucket, BigDecimal.valueOf(amount), orders, units);
	}

	@Test
	@DisplayName("DAY: un límite por día más el inicio del día siguiente, a medianoche de Santiago")
	void dailyBoundaries() {
		List<Instant> boundaries = SalesSeries.boundaries(date(11, 1), date(11, 7), SalesGrouping.DAY, ZONE);

		assertThat(boundaries).hasSize(8);
		assertThat(boundaries.getFirst()).isEqualTo(Instant.parse("2026-11-01T03:00:00Z"));
		assertThat(boundaries.getLast()).isEqualTo(Instant.parse("2026-11-08T03:00:00Z"));
	}

	@Test
	@DisplayName("WEEK: lunes a domingo con los extremos recortados al rango")
	void weeklyIntervalsAreClipped() {
		SalesSeries series = SalesSeries.of(date(11, 4), date(11, 20), SalesGrouping.WEEK, List.of());

		assertThat(series.intervals()).extracting(SalesInterval::start, SalesInterval::end)
			.containsExactly(tuple(date(11, 4), date(11, 8)),
					tuple(date(11, 9), date(11, 15)),
					tuple(date(11, 16), date(11, 20)));
	}

	@Test
	@DisplayName("MONTH: meses calendario con el primero y el último recortados al rango")
	void monthlyIntervalsAreClipped() {
		SalesSeries series = SalesSeries.of(date(9, 15), date(11, 10), SalesGrouping.MONTH, List.of());

		assertThat(series.intervals()).extracting(SalesInterval::start, SalesInterval::end)
			.containsExactly(tuple(date(9, 15), date(9, 30)),
					tuple(date(10, 1), date(10, 31)),
					tuple(date(11, 1), date(11, 10)));
	}

	@Test
	@DisplayName("Un rango de un día produce un único intervalo")
	void singleDayRange() {
		assertThat(SalesSeries.of(date(11, 1), date(11, 1), SalesGrouping.DAY, List.of()).intervals()).hasSize(1);
		assertThat(SalesSeries.of(date(11, 1), date(11, 1), SalesGrouping.WEEK, List.of()).intervals()).hasSize(1);
		assertThat(SalesSeries.of(date(11, 1), date(11, 1), SalesGrouping.MONTH, List.of()).intervals()).hasSize(1);
	}

	@Test
	@DisplayName("Los días del cambio de hora duran 25 h (abril) y 23 h (septiembre)")
	void daylightSavingDaysKeepTheirRealLength() {
		List<Instant> april = SalesSeries.boundaries(LocalDate.of(2026, 4, 4), LocalDate.of(2026, 4, 4),
				SalesGrouping.DAY, ZONE);
		List<Instant> september = SalesSeries.boundaries(date(9, 6), date(9, 6), SalesGrouping.DAY, ZONE);

		assertThat(Duration.between(april.get(0), april.get(1))).isEqualTo(Duration.ofHours(25));
		assertThat(Duration.between(september.get(0), september.get(1))).isEqualTo(Duration.ofHours(23));
		assertThat(september.get(0)).isEqualTo(Instant.parse("2026-09-06T04:00:00Z"));
	}

	@Test
	@DisplayName("US1-1: los intervalos sin ventas valen 0 y los totales suman los que tienen")
	void fillsGapsAndTotals() {
		SalesSeries series = SalesSeries.of(date(11, 1), date(11, 7), SalesGrouping.DAY,
				List.of(row(3, 10000, 1, 2), row(5, 5000, 1, 1)));

		assertThat(series.intervals()).hasSize(7);
		assertThat(series.intervals().get(2).amount()).isEqualByComparingTo("10000");
		assertThat(series.intervals().get(2).orders()).isEqualTo(1);
		assertThat(series.intervals().get(2).units()).isEqualTo(2);
		assertThat(series.intervals().get(4).amount()).isEqualByComparingTo("5000");
		assertThat(series.intervals().get(0).amount()).isEqualByComparingTo("0");
		assertThat(series.intervals().get(0).orders()).isZero();
		assertThat(series.intervals().get(0).units()).isZero();
		assertThat(series.totalAmount()).isEqualByComparingTo("15000");
		assertThat(series.totalOrders()).isEqualTo(2);
		assertThat(series.totalUnits()).isEqualTo(3);
		assertThat(series.averageTicket()).isEqualByComparingTo("7500");
	}

	@Test
	@DisplayName("El ticket promedio redondea HALF_UP a pesos enteros y vale 0 sin órdenes")
	void averageTicketRoundsHalfUp() {
		SalesSeries up = SalesSeries.of(date(11, 1), date(11, 1), SalesGrouping.DAY, List.of(row(1, 10001, 2, 2)));
		SalesSeries down = SalesSeries.of(date(11, 1), date(11, 1), SalesGrouping.DAY, List.of(row(1, 10000, 3, 3)));
		SalesSeries empty = SalesSeries.of(date(11, 1), date(11, 1), SalesGrouping.DAY, List.of());

		assertThat(up.averageTicket()).isEqualByComparingTo("5001");
		assertThat(down.averageTicket()).isEqualByComparingTo("3333");
		assertThat(empty.totalAmount()).isEqualByComparingTo("0");
		assertThat(empty.averageTicket()).isEqualByComparingTo("0");
	}

	@Test
	@DisplayName("Los invariantes de SalesInterval y del bucket se validan")
	void rejectsInvalidValues() {
		assertThatThrownBy(() -> new SalesInterval(date(11, 2), date(11, 1), BigDecimal.ZERO, 0, 0))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new SalesInterval(date(11, 1), date(11, 1), BigDecimal.valueOf(-1), 0, 0))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new SalesInterval(date(11, 1), date(11, 1), BigDecimal.ZERO, -1, 0))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new SalesInterval(date(11, 1), date(11, 1), BigDecimal.ZERO, 0, -1))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(
				() -> SalesSeries.of(date(11, 1), date(11, 7), SalesGrouping.DAY, List.of(row(8, 1000, 1, 1))))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(
				() -> SalesSeries.of(date(11, 1), date(11, 7), SalesGrouping.DAY, List.of(row(0, 1000, 1, 1))))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("En 1.096 días WEEK produce a lo más 158 intervalos y MONTH a lo más 37")
	void intervalCountsStayBounded() {
		LocalDate to = date(11, 12);
		LocalDate from = to.minusDays(1095);

		assertThat(SalesSeries.of(from, to, SalesGrouping.WEEK, List.of()).intervals().size()).isLessThanOrEqualTo(158);
		assertThat(SalesSeries.of(from, to, SalesGrouping.MONTH, List.of()).intervals().size())
			.isLessThanOrEqualTo(37);
	}

}
