package com.mangateca.api.order.web;

import com.mangateca.api.order.domain.ReturnReason;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Cuerpo de {@code POST /api/v1/orders/{orderId}/return-requests}. */
@Schema(name = "CreateReturnRequestRequest")
public record CreateReturnRequestRequest(
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) @NotNull @Nullable ReturnReason reason,
		@Schema(maxLength = 1000, nullable = true,
				description = "Opcional. Se recorta antes de guardar; en blanco queda sin comentario.") @Size(
						max = 1000, message = "el comentario no puede superar 1000 caracteres") @Nullable String comment,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "Entre 1 y 50 líneas de la orden, sin repetir.") @NotEmpty @Size(max = 50,
						message = "no puede haber más de 50 líneas") @Nullable List<@Valid @NotNull Line> lines) {

	/** Unidades de una línea de la orden. */
	@Schema(name = "CreateReturnRequestLine")
	public record Line(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) @NotNull @Nullable UUID orderLineId,
			@Schema(requiredMode = Schema.RequiredMode.REQUIRED, minimum = "1",
					description = "No puede superar lo comprado (400).") @NotNull @Min(1) @Nullable Integer quantity) {
	}

}
