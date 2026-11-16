package com.mangateca.api.cart.web;

import io.swagger.v3.oas.annotations.media.Schema;

/** Carrito de invitado recién creado con su credencial, que no se vuelve a devolver. */
@Schema(description = "Carrito de invitado recién creado")
public record GuestCartCreatedResponse(
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, minLength = 43, maxLength = 43,
				description = "Credencial opaca (32 bytes en Base64 URL). Se devuelve solo aquí: se envía en la cabecera `Guest-Cart-Token` y en el cuerpo de la fusión.") String guestCartToken,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) CartResponse cart) {

	/** Nunca expone la credencial en claro. */
	@Override
	public String toString() {
		return "GuestCartCreatedResponse[cart=" + this.cart + "]";
	}

}
