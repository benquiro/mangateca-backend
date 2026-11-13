package com.mangateca.api.order.web;

import com.mangateca.api.order.domain.SalesGrouping;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;

/** Serie de ventas del rango: un intervalo por día, semana o mes y los totales (montos en CLP, sin decimales). */
@Schema(name = "SalesReportResponse", requiredProperties = { "from", "to", "groupBy", "intervals", "totals" })
public record SalesReportResponse(LocalDate from, LocalDate to, SalesGrouping groupBy, List<Interval> intervals,
		Totals totals) {

	/** Ventas de un intervalo de días inclusivos; 0 cuando no hubo ventas. */
	@Schema(name = "SalesInterval", requiredProperties = { "start", "end", "amount", "orders", "units" })
	public record Interval(LocalDate start, LocalDate end, long amount, long orders, long units) {
	}

	/** Totales del rango; {@code averageTicket} es el monto por orden, redondeado a pesos enteros. */
	@Schema(name = "SalesTotals", requiredProperties = { "amount", "orders", "units", "averageTicket" })
	public record Totals(long amount, long orders, long units, long averageTicket) {
	}

}
