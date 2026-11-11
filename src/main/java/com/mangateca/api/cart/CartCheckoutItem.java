package com.mangateca.api.cart;

import java.util.UUID;

/** API pública del módulo {@code cart}, consumida por {@code order}: una línea del carrito vaciado. */
public record CartCheckoutItem(UUID productId, int quantity) {
}
