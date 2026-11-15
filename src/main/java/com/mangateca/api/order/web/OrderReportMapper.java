package com.mangateca.api.order.web;

import com.mangateca.api.catalog.Money;
import com.mangateca.api.order.application.reporting.BestSeller;
import com.mangateca.api.order.application.reporting.BestSellersReport;
import com.mangateca.api.order.application.reporting.PendingOrder;
import com.mangateca.api.order.application.reporting.PendingOrdersSummary;
import com.mangateca.api.order.domain.SalesInterval;
import com.mangateca.api.order.domain.SalesSeries;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/** Mapeo de los informes a sus DTO; el dinero (CLP, escala 0) se publica como entero exacto. */
@Mapper(componentModel = "spring")
public interface OrderReportMapper {

	@Mapping(target = "totals", source = "series")
	SalesReportResponse toResponse(SalesSeries series);

	@Mapping(target = "amount", source = "totalAmount")
	@Mapping(target = "orders", source = "totalOrders")
	@Mapping(target = "units", source = "totalUnits")
	@Mapping(target = "averageTicket", source = "averageTicket")
	SalesReportResponse.Totals toTotals(SalesSeries series);

	SalesReportResponse.Interval toInterval(SalesInterval interval);

	PendingOrdersReportResponse toResponse(PendingOrdersSummary summary);

	PendingOrdersReportResponse.Item toItem(PendingOrder order);

	@Mapping(target = "from", source = "period.from")
	@Mapping(target = "to", source = "period.to")
	BestSellersReportResponse toResponse(BestSellersReport report);

	BestSellersReportResponse.Item toItem(BestSeller seller);

	default long amount(Money amount) {
		return amount.clpValue();
	}

}
