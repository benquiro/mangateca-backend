package com.mangateca.api.inventory.web;

import com.mangateca.api.inventory.application.LowStockSummary;
import com.mangateca.api.inventory.application.StockAdjustmentResult;
import com.mangateca.api.inventory.application.StockAvailability;
import com.mangateca.api.inventory.application.StockLevelItem;
import com.mangateca.api.inventory.application.StockView;
import com.mangateca.api.inventory.domain.StockMovement;
import org.mapstruct.Mapper;

/** Mapeo de vistas del inventario a DTOs de respuesta. */
@Mapper(componentModel = "spring")
public interface InventoryMapper {

	StockResponse toResponse(StockView view);

	StockMovementResponse toResponse(StockMovement movement);

	StockAdjustmentResponse toResponse(StockAdjustmentResult result);

	StockAvailabilityResponse toResponse(StockAvailability availability);

	StockLevelItemResponse toResponse(StockLevelItem item);

	LowStockReportResponse toResponse(LowStockSummary summary);

	LowStockReportResponse.Item toLowStockItem(StockLevelItem item);

}
