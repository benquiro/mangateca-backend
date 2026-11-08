package com.mangateca.api.inventory.web;

import com.mangateca.api.inventory.application.StockView;
import org.mapstruct.Mapper;

/** Mapeo de vistas del inventario a DTOs de respuesta. */
@Mapper(componentModel = "spring")
public interface InventoryMapper {

	StockResponse toResponse(StockView view);

}
