package com.mangateca.api.inventory.web;

import com.mangateca.api.catalog.ProductStatus;
import java.util.UUID;

/** Stock de un producto en el listado administrativo. */
public record StockLevelItemResponse(UUID productId, String title, ProductStatus status, int quantity,
		boolean lowStock, long version) {

}
