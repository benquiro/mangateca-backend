package com.mangateca.api.order.domain;

import com.mangateca.api.catalog.Money;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Serie de ventas de un rango: un intervalo por día, semana (lunes a domingo) o mes calendario, con los extremos
 * recortados al rango, los intervalos sin ventas en 0, los totales y el ticket promedio (FR-007, FR-008). Los límites
 * se calculan en Java con la zona de la tienda; la consulta solo agrega por {@code width_bucket} (research R4).
 */
public record SalesSeries(LocalDate from, LocalDate to, SalesGrouping groupBy, List<SalesInterval> intervals,
		Money totalAmount, long totalOrders, long totalUnits, Money averageTicket) {

	public SalesSeries {
		intervals = List.copyOf(intervals);
	}

	/**
	 * Inicio de cada intervalo más el inicio del día siguiente a {@code to}, todos a medianoche de {@code zone}: los
	 * {@code n + 1} límites de {@code n} intervalos contiguos (un día de cambio de hora dura 23 o 25 horas).
	 */
	public static List<Instant> boundaries(LocalDate from, LocalDate to, SalesGrouping groupBy, ZoneId zone) {
		List<Instant> boundaries = new ArrayList<>();
		for (LocalDate start : starts(from, to, groupBy)) {
			boundaries.add(start.atStartOfDay(zone).toInstant());
		}
		boundaries.add(to.plusDays(1).atStartOfDay(zone).toInstant());
		return List.copyOf(boundaries);
	}

	/** Arma la serie con las cifras de {@code rows}; los intervalos sin fila valen 0. */
	public static SalesSeries of(LocalDate from, LocalDate to, SalesGrouping groupBy, List<SalesBucketRow> rows) {
		List<LocalDate> starts = starts(from, to, groupBy);
		Map<Integer, SalesBucketRow> byBucket = new HashMap<>();
		for (SalesBucketRow row : rows) {
			if (row.bucket() < 1 || row.bucket() > starts.size()) {
				throw new IllegalArgumentException("bucket fuera de rango: " + row.bucket());
			}
			byBucket.put(row.bucket(), row);
		}
		List<SalesInterval> intervals = new ArrayList<>();
		Money totalAmount = Money.zero();
		long totalOrders = 0;
		long totalUnits = 0;
		for (int i = 0; i < starts.size(); i++) {
			LocalDate end = i + 1 < starts.size() ? starts.get(i + 1).minusDays(1) : to;
			SalesBucketRow row = byBucket.get(i + 1);
			Money amount = row == null ? Money.zero() : Money.nonNegative(row.amount());
			long orders = row == null ? 0 : row.orders();
			long units = row == null ? 0 : row.units();
			intervals.add(new SalesInterval(starts.get(i), end, amount, orders, units));
			totalAmount = totalAmount.plus(amount);
			totalOrders += orders;
			totalUnits += units;
		}
		Money averageTicket = totalOrders == 0 ? Money.zero()
				: Money.nonNegative(totalAmount.amount().divide(BigDecimal.valueOf(totalOrders), 0, RoundingMode.HALF_UP));
		return new SalesSeries(from, to, groupBy, intervals, totalAmount, totalOrders, totalUnits, averageTicket);
	}

	private static List<LocalDate> starts(LocalDate from, LocalDate to, SalesGrouping groupBy) {
		List<LocalDate> starts = new ArrayList<>();
		LocalDate start = from;
		while (!start.isAfter(to)) {
			starts.add(start);
			start = switch (groupBy) {
				case DAY -> start.plusDays(1);
				case WEEK -> start.with(TemporalAdjusters.next(DayOfWeek.MONDAY));
				case MONTH -> start.withDayOfMonth(1).plusMonths(1);
			};
		}
		return starts;
	}

}
