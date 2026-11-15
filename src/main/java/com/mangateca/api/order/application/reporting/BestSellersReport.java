package com.mangateca.api.order.application.reporting;

import java.util.List;

/** Ranking de productos más vendidos del período resuelto (fechas por defecto aplicadas). */
public record BestSellersReport(ReportPeriod period, List<BestSeller> items) {

	public BestSellersReport {
		items = List.copyOf(items);
	}

}
