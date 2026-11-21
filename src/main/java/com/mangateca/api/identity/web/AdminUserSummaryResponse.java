package com.mangateca.api.identity.web;

import io.swagger.v3.oas.annotations.media.Schema;

/** Resumen de cuentas: total y administradoras, sin paginar el listado. */
public record AdminUserSummaryResponse(
    @Schema(
            description = "Cuentas de cualquier rol y estado.",
            requiredMode = Schema.RequiredMode.REQUIRED)
        long totalAccounts,
    @Schema(
            description = "Cuentas con rol ADMIN, habilitadas o no.",
            requiredMode = Schema.RequiredMode.REQUIRED)
        long adminCount) {}
