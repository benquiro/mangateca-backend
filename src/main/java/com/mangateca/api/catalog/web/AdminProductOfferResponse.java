package com.mangateca.api.catalog.web;

import java.time.Instant;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

/** Oferta de un producto para el administrador; {@code active} se calcula con el reloj en el momento de la lectura. */
public record AdminProductOfferResponse(UUID id, long salePrice, long previousPrice, Instant startsAt, Instant endsAt,
		@Schema(description = "Vigente ahora: `startsAt <= ahora < endsAt`") boolean active) {

}
