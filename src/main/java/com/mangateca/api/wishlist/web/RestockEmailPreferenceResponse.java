package com.mangateca.api.wishlist.web;

import io.swagger.v3.oas.annotations.media.Schema;

/** Estado de la preferencia de correo de reposición del cliente. */
public record RestockEmailPreferenceResponse(
		@Schema(description = "Si el cliente recibe correo cuando un producto de su lista vuelve a tener stock.") boolean enabled) {

}
