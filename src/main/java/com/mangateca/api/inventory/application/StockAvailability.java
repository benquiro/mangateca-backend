package com.mangateca.api.inventory.application;

import java.util.UUID;

/** Disponibilidad pública de un producto publicado: hay unidades o está agotado, sin cantidades. */
public record StockAvailability(UUID productId, boolean available) {

}
