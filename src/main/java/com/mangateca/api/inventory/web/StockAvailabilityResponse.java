package com.mangateca.api.inventory.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/** Disponibilidad pública de un producto: sin cantidades, versión ni umbral. */
@Schema(description = "Disponibilidad pública de un producto publicado")
public record StockAvailabilityResponse(UUID productId, boolean available) {

}
