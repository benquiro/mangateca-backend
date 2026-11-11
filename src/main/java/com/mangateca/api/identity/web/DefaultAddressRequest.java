package com.mangateca.api.identity.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Direccion propia que pasa a ser la predeterminada. */
public record DefaultAddressRequest(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @NotNull @Nullable UUID addressId) {}
