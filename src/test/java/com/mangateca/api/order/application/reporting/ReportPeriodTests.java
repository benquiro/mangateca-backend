package com.mangateca.api.order.application.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ReportPeriodTests {

	private static final LocalDate TODAY = LocalDate.of(2026, 11, 12);

	private static ReportPeriod resolve(LocalDate from, LocalDate to, int maxDays, String context) {
		return ReportPeriod.resolve(from, to, TODAY, maxDays, context);
	}

	private static void assertRejectedInFrom(LocalDate from, LocalDate to, int maxDays, String context,
			String... messageParts) {
		assertThatThrownBy(() -> resolve(from, to, maxDays, context)).isInstanceOfSatisfying(
				InvalidReportPeriodException.class, ex -> {
					assertThat(ex.errors()).hasSize(1);
					assertThat(ex.errors().get(0).field()).isEqualTo("from");
					assertThat(ex.errors().get(0).message()).isNotBlank();
					for (String part : messageParts) {
						assertThat(ex.errors().get(0).message()).contains(part);
					}
				});
	}

	@Test
	@DisplayName("Sin parámetros: los últimos 30 días terminan hoy")
	void defaultsToTheLast30Days() {
		ReportPeriod period = resolve(null, null, 366, "");

		assertThat(period.from()).isEqualTo(LocalDate.of(2026, 10, 14));
		assertThat(period.to()).isEqualTo(TODAY);
	}

	@Test
	@DisplayName("Solo to: from es 29 días antes")
	void defaultsFromWhenOnlyToIsGiven() {
		ReportPeriod period = resolve(null, LocalDate.of(2026, 11, 5), 366, "");

		assertThat(period.from()).isEqualTo(LocalDate.of(2026, 10, 7));
		assertThat(period.to()).isEqualTo(LocalDate.of(2026, 11, 5));
	}

	@Test
	@DisplayName("Solo from: to es hoy")
	void defaultsToWhenOnlyFromIsGiven() {
		ReportPeriod period = resolve(LocalDate.of(2026, 11, 1), null, 366, "");

		assertThat(period.from()).isEqualTo(LocalDate.of(2026, 11, 1));
		assertThat(period.to()).isEqualTo(TODAY);
	}

	@Test
	@DisplayName("from posterior a to se rechaza en from")
	void rejectsFromAfterTo() {
		assertRejectedInFrom(LocalDate.of(2026, 11, 7), LocalDate.of(2026, 11, 1), 366, "");
	}

	@Test
	@DisplayName("Solo from posterior a hoy se rechaza en from")
	void rejectsFromAfterTodayWhenToIsMissing() {
		assertRejectedInFrom(LocalDate.of(2026, 12, 1), null, 366, "");
	}

	@Test
	@DisplayName("Máximo 366 días con ambos extremos incluidos; el mensaje nombra el máximo y la agrupación")
	void enforcesTheDailyMaximum() {
		ReportPeriod accepted = resolve(LocalDate.of(2025, 11, 12), TODAY, 366, " con groupBy=DAY");

		assertThat(accepted.from()).isEqualTo(LocalDate.of(2025, 11, 12));
		assertRejectedInFrom(LocalDate.of(2025, 11, 11), TODAY, 366, " con groupBy=DAY", "366", "groupBy=DAY");
	}

	@Test
	@DisplayName("Máximo 1.096 días para semana, mes y más vendidos")
	void enforcesTheLongMaximum() {
		ReportPeriod accepted = resolve(LocalDate.of(2023, 11, 13), TODAY, 1096, "");

		assertThat(accepted.from()).isEqualTo(LocalDate.of(2023, 11, 13));
		assertRejectedInFrom(LocalDate.of(2023, 11, 12), TODAY, 1096, "", "1096");
	}

	@Test
	@DisplayName("Las fechas futuras se aceptan")
	void acceptsFutureDates() {
		ReportPeriod period = resolve(LocalDate.of(2026, 11, 10), LocalDate.of(2026, 11, 20), 366, "");

		assertThat(period.to()).isEqualTo(LocalDate.of(2026, 11, 20));
	}

	@Test
	@DisplayName("Los límites son medianoche de Santiago: inicio inclusivo, fin exclusivo")
	void boundsAreStoreMidnights() {
		ReportPeriod period = new ReportPeriod(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 1));

		assertThat(period.startInclusive()).isEqualTo(Instant.parse("2026-11-01T03:00:00Z"));
		assertThat(period.endExclusive()).isEqualTo(Instant.parse("2026-11-02T03:00:00Z"));
	}

	@Test
	@DisplayName("Un rango que incluye el cambio de hora de septiembre empieza a las 04:00 UTC ese día")
	void respectsTheDaylightSavingGap() {
		ReportPeriod period = new ReportPeriod(LocalDate.of(2026, 9, 6), LocalDate.of(2026, 9, 6));

		assertThat(period.startInclusive()).isEqualTo(Instant.parse("2026-09-06T04:00:00Z"));
	}

	@Test
	@DisplayName("El constructor rechaza from posterior a to")
	void canonicalConstructorRejectsInvertedRange() {
		assertThatThrownBy(() -> new ReportPeriod(LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 1)))
			.isInstanceOf(IllegalArgumentException.class);
	}

}
