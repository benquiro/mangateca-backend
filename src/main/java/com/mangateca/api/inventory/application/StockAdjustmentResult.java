package com.mangateca.api.inventory.application;

import com.mangateca.api.inventory.domain.StockMovement;

/** Stock resultante de un ajuste aceptado y el movimiento que lo registra. */
public record StockAdjustmentResult(StockView stock, StockMovement movement) {
}
