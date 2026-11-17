package com.mangateca.api.order.web;

import com.mangateca.api.catalog.Money;
import com.mangateca.api.order.application.OrderDetail;
import com.mangateca.api.order.application.OrderSummary;
import com.mangateca.api.order.application.returns.ReturnRequestView;
import com.mangateca.api.order.domain.ShippingAddress;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/** Mapeo de las vistas de órdenes a sus DTO; el dinero (CLP, escala 0) se publica como entero exacto. */
@Mapper(componentModel = "spring")
public interface OrderMapper {

	@Mapping(target = "id", source = "summary.id")
	@Mapping(target = "createdAt", source = "summary.createdAt")
	@Mapping(target = "status", source = "summary.status")
	@Mapping(target = "productsSubtotal", source = "summary.productsSubtotal")
	@Mapping(target = "shippingCost", source = "summary.shippingCost")
	@Mapping(target = "total", source = "summary.total")
	@Mapping(target = "totalQuantity", source = "summary.totalQuantity")
	OrderDetailResponse toResponse(OrderDetail detail);

	OrderSummaryResponse toResponse(OrderSummary summary);

	@Mapping(target = "id", source = "summary.id")
	@Mapping(target = "createdAt", source = "summary.createdAt")
	@Mapping(target = "status", source = "summary.status")
	@Mapping(target = "productsSubtotal", source = "summary.productsSubtotal")
	@Mapping(target = "shippingCost", source = "summary.shippingCost")
	@Mapping(target = "total", source = "summary.total")
	@Mapping(target = "totalQuantity", source = "summary.totalQuantity")
	@Mapping(target = "customerId", source = "summary.customerId")
	@Mapping(target = "customerName", source = "summary.customerName")
	@Mapping(target = "customerEmail", source = "summary.customerEmail")
	AdminOrderDetailResponse toAdminResponse(OrderDetail detail);

	AdminOrderSummaryResponse toAdminResponse(OrderSummary summary);

	ShippingAddressResponse toResponse(ShippingAddress address);

	OrderLineResponse toResponse(OrderDetail.Line line);

	StatusChangeResponse toResponse(OrderDetail.StatusChange change);

	AdminStatusChangeResponse toAdminResponse(OrderDetail.StatusChange change);

	RefundResponse toResponse(OrderDetail.RefundView refund);

	ShipmentResponse toResponse(OrderDetail.ShipmentView shipment);

	ShipmentCorrectionResponse toResponse(OrderDetail.CorrectionView correction);

	PaymentAttemptResponse toResponse(OrderDetail.Attempt attempt);

	@Mapping(target = "status", source = "status")
	ReturnRequestResponse toResponse(ReturnRequestView request);

	ReturnRequestResponse.Customer toResponse(ReturnRequestView.Customer customer);

	ReturnRequestLineResponse toResponse(ReturnRequestView.Line line);

	default long amount(Money amount) {
		return amount.clpValue();
	}

}
