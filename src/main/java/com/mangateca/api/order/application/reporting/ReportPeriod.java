package com.mangateca.api.order.application.reporting;

import com.mangateca.api.order.application.query.OrderSearchCriteria;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Período de un informe: días de calendario inclusivos de la zona de la tienda (FR-007, FR-009, FR-010). Los valores
 * por defecto y las validaciones de orden y duración viven en {@link #resolve}.
 */
public record ReportPeriod(LocalDate from, LocalDate to) {

	/** Días del período por defecto: hoy y los 29 anteriores. */
	private static final int DEFAULT_DAYS = 30;

	public ReportPeriod {
		Objects.requireNonNull(from, "from");
		Objects.requireNonNull(to, "to");
		if (from.isAfter(to)) {
			throw new IllegalArgumentException("\"from\" posterior a \"to\"");
		}
	}

	/**
	 * Resuelve los valores por defecto ({@code to} = hoy, {@code from} = {@code to} − 29 días) y valida. Falla con
	 * {@link InvalidReportPeriodException} si {@code from} es posterior a {@code to} o si el rango, con ambos extremos
	 * incluidos, supera {@code maxDays}. {@code context} se añade al mensaje para nombrar la agrupación (puede estar
	 * vacío). Las fechas futuras se aceptan.
	 */
	public static ReportPeriod resolve(@Nullable LocalDate from, @Nullable LocalDate to, LocalDate today, int maxDays,
			String context) {
		LocalDate end = to != null ? to : today;
		LocalDate start = from != null ? from : end.minusDays(DEFAULT_DAYS - 1L);
		if (start.isAfter(end)) {
			throw new InvalidReportPeriodException("\"from\" no puede ser posterior a \"to\"");
		}
		if (end.toEpochDay() - start.toEpochDay() + 1 > maxDays) {
			throw new InvalidReportPeriodException("el rango no puede superar " + maxDays + " días" + context);
		}
		return new ReportPeriod(start, end);
	}

	/** Inicio inclusivo: 00:00 de {@code from} en la zona de la tienda. */
	public Instant startInclusive() {
		return from.atStartOfDay(OrderSearchCriteria.STORE_ZONE).toInstant();
	}

	/** Fin exclusivo: 00:00 del día siguiente a {@code to} en la zona de la tienda. */
	public Instant endExclusive() {
		return to.plusDays(1).atStartOfDay(OrderSearchCriteria.STORE_ZONE).toInstant();
	}

}
