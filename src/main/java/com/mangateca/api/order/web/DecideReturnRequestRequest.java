package com.mangateca.api.order.web;

import com.mangateca.api.order.domain.ReturnStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/** Cuerpo de {@code PUT /api/v1/admin/return-requests/{id}/status}: {@code ACCEPTED} o {@code REJECTED}. */
@Schema(name = "DecideReturnRequestRequest")
public record DecideReturnRequestRequest(
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				allowableValues = { "ACCEPTED", "REJECTED" }) @NotNull @Nullable ReturnStatus status,
		@Schema(maxLength = 1000, nullable = true,
				description = "Obligatorio con REJECTED; se recorta antes de guardar.") @Size(max = 1000,
						message = "el comentario no puede superar 1000 caracteres") @Nullable String comment) {
}
