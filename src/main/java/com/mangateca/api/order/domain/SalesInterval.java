package com.mangateca.api.order.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/** Ventas de un intervalo de días de calendario (inclusivos) de la zona de la tienda. */
public record SalesInterval(LocalDate start, LocalDate end, BigDecimal amount, long orders, long units) {

	public SalesInterval {
		Objects.requireNonNull(start, "start");
		Objects.requireNonNull(end, "end");
		Objects.requireNonNull(amount, "amount");
		if (start.isAfter(end)) {
			throw new IllegalArgumentException("\"start\" posterior a \"end\"");
		}
		if (amount.signum() < 0 || orders < 0 || units < 0) {
			throw new IllegalArgumentException("monto y conteos no pueden ser negativos");
		}
	}

}
