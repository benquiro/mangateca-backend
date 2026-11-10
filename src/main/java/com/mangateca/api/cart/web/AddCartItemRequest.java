package com.mangateca.api.cart.web;

import com.mangateca.api.cart.application.AddCartItemCommand;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Cuerpo de {@code POST /api/v1/carts/me/items}. */
@Schema(description = "Producto y unidades a agregar")
public record AddCartItemRequest(@NotNull @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @Nullable UUID productId,
		@NotNull @Min(value = 1, message = AddCartItemRequest.QUANTITY_MESSAGE) @Max(value = 10,
				message = AddCartItemRequest.QUANTITY_MESSAGE) @Schema(requiredMode = Schema.RequiredMode.REQUIRED,
						minimum = "1", maximum = "10",
						description = "Unidades a sumar a la línea del producto.") @Nullable Integer quantity) {

	static final String QUANTITY_MESSAGE = "la cantidad de la línea debe estar entre 1 y 10";

	/** Solo tras {@code @Valid}: ambos campos están presentes. */
	AddCartItemCommand toCommand() {
		return new AddCartItemCommand(Objects.requireNonNull(productId),
				Objects.requireNonNull(quantity));
	}

}
