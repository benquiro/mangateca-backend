package com.mangateca.api.order.domain;

import java.math.BigDecimal;
import java.util.UUID;

/** Fila del ranking: ventas del producto en el rango y el último título congelado en una de sus líneas. */
public record BestSellerRow(UUID productId, long units, BigDecimal amount, String lastTitle) {

}
