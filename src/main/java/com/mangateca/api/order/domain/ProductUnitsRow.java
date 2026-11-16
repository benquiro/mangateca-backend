package com.mangateca.api.order.domain;

import java.util.UUID;

/** Unidades vendidas de un producto en un rango (proyección del catálogo, research R2). */
public record ProductUnitsRow(UUID productId, long units) {

}
