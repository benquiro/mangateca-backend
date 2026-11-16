package com.mangateca.api.catalog.web;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Cuerpo de alta o edición de una oferta: {@code previousPrice > salePrice} y {@code endsAt > startsAt}. */
@ValidOfferRequest
public record AdminProductOfferRequest(
		@Schema(description = "Precio de venta durante la oferta, en pesos chilenos (CLP)", minimum = "1")
		@NotNull(message = "salePrice es obligatorio") @Min(value = 1, message = "salePrice debe ser mayor que 0") @Nullable Long salePrice,
		@Schema(description = "Precio anterior que se muestra tachado; debe ser mayor que `salePrice`", minimum = "2")
		@NotNull(message = "previousPrice es obligatorio") @Min(value = 2, message = "previousPrice debe ser mayor que 1") @Nullable Long previousPrice,
		@Schema(description = "Inicio de la vigencia, inclusivo (ISO 8601 con zona)")
		@NotNull(message = "startsAt es obligatorio") @Nullable Instant startsAt,
		@Schema(description = "Fin de la vigencia, exclusivo: en este instante la oferta ya no rige; debe ser posterior a `startsAt`")
		@NotNull(message = "endsAt es obligatorio") @Nullable Instant endsAt) {

}
