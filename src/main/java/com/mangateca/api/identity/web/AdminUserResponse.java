package com.mangateca.api.identity.web;

import com.mangateca.api.identity.AccountStatus;
import com.mangateca.api.identity.Role;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/** Cuenta en el listado administrativo. Sin telefono, hash, contador de fallos ni tokens. */
public record AdminUserResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
    @Schema(
            format = "email",
            example = "ana.perez@mail.cl",
            requiredMode = Schema.RequiredMode.REQUIRED)
        String email,
    @Schema(example = "Ana Pérez", requiredMode = Schema.RequiredMode.REQUIRED) String displayName,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Role role,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) AccountStatus status,
    @Schema(
            description = "Bloqueo temporal por intentos fallidos vigente (feature 002, FR-010).",
            requiredMode = Schema.RequiredMode.REQUIRED)
        boolean temporarilyLocked,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant createdAt) {}
