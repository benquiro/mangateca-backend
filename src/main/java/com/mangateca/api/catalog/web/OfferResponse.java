package com.mangateca.api.catalog.web;

import java.time.Instant;

import io.swagger.v3.oas.annotations.media.Schema;

/** Oferta vigente de un producto: el {@code price} del producto ya es {@code salePrice}. */
@Schema(description = "Oferta vigente: `salePrice` es el precio actual (igual al `price` del producto), `previousPrice` el precio anterior y `endsAt` el instante exacto en que termina")
public record OfferResponse(long salePrice, long previousPrice, Instant endsAt) {

}
