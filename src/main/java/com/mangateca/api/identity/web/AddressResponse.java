package com.mangateca.api.identity.web;

import com.mangateca.api.identity.domain.ChileanRegion;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Direccion de la libreta. {@code complement} y {@code postalCode} siempre presentes (null si no hay). */
public record AddressResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String recipient,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "+56912345678") String phone,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String street,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) @Nullable String complement,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String commune,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ChileanRegion region,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) @Nullable String postalCode,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean isDefault,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant createdAt,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant updatedAt) {}
