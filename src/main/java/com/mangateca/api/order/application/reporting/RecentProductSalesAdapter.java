package com.mangateca.api.order.application.reporting;

import com.mangateca.api.catalog.RecentProductSales;
import com.mangateca.api.order.domain.OrderReportRepository;
import com.mangateca.api.order.domain.ProductUnitsRow;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Implementa el puerto de ventas recientes del catálogo con la consulta de informes de pedidos (research R2). */
@Service
@Transactional(readOnly = true)
class RecentProductSalesAdapter implements RecentProductSales {

	private final OrderReportRepository reports;

	RecentProductSalesAdapter(OrderReportRepository reports) {
		this.reports = reports;
	}

	@Override
	public Map<UUID, Long> unitsSoldSince(Instant since) {
		return reports.unitsSoldSince(since)
			.stream()
			.collect(Collectors.toUnmodifiableMap(ProductUnitsRow::productId, ProductUnitsRow::units));
	}

}
