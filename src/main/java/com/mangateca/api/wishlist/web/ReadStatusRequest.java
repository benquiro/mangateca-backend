package com.mangateca.api.wishlist.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;

/** Cuerpo de las rutas de lectura: solo se admite {@code true} (los avisos no se desmarcan, R5). */
public record ReadStatusRequest(
		@Schema(description = "Debe ser true: marcar como no leído queda fuera de alcance.", requiredMode = Schema.RequiredMode.REQUIRED)
		@NotNull(message = "read es obligatorio") @AssertTrue(message = "read debe ser true") Boolean read) {

}
