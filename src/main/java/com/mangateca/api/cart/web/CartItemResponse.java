package com.mangateca.api.cart.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.mangateca.api.cart.domain.CartLineStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Línea del carrito con precio vigente en CLP. */
@Schema(description = "Línea del carrito con precio vigente")
public record CartItemResponse(UUID productId, String title, @Schema(format = "uri") String coverUrl,
		@Schema(description = "Precio vigente en CLP. Ausente si `status` = UNAVAILABLE.",
				requiredMode = Schema.RequiredMode.NOT_REQUIRED) @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable Long unitPrice,
		@Schema(minimum = "1", maximum = "10") int quantity,
		@Schema(description = "unitPrice x quantity. Ausente si `status` = UNAVAILABLE.",
				requiredMode = Schema.RequiredMode.NOT_REQUIRED) @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable Long subtotal,
		CartLineStatus status) {

}
