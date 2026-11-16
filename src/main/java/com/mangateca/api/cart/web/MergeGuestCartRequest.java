package com.mangateca.api.cart.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.jspecify.annotations.Nullable;

/** Cuerpo de {@code POST /api/v1/carts/me/merges}: la credencial del carrito de invitado. */
@Schema(description = "Credencial del carrito de invitado que se fusiona")
public record MergeGuestCartRequest(
		@NotNull @Pattern(regexp = GuestCartController.TOKEN_FORMAT, message = GuestCartController.TOKEN_MESSAGE) @Schema(
				requiredMode = Schema.RequiredMode.REQUIRED, minLength = 43, maxLength = 43,
				description = "La misma credencial devuelta al crear el carrito de invitado.") @Nullable String guestCartToken) {

	/** Nunca expone la credencial en claro. */
	@Override
	public String toString() {
		return "MergeGuestCartRequest[]";
	}

}
