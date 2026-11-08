package com.mangateca.api.inventory.application;

import com.mangateca.api.catalog.ProductStatus;
import java.util.UUID;

/** Fila del listado de stocks: producto, estado, cantidad e indicador de stock bajo ya calculado. */
public record StockLevelItem(UUID productId, String title, ProductStatus status, int quantity, boolean lowStock,
		long version) {

}
