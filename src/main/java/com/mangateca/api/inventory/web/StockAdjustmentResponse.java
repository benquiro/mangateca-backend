package com.mangateca.api.inventory.web;

/** Resultado de un ajuste aceptado: el stock resultante y el movimiento registrado. */
public record StockAdjustmentResponse(StockResponse stock, StockMovementResponse movement) {
}
