package com.mangateca.api.identity.web;

import com.mangateca.api.identity.Role;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Perfil propio, sin datos sensibles. {@code phone} siempre presente (null si no hay). */
public record ProfileResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
    @Schema(format = "email", requiredMode = Schema.RequiredMode.REQUIRED) String email,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String displayName,
    @Schema(
            requiredMode = Schema.RequiredMode.REQUIRED,
            nullable = true,
            example = "+56912345678")
        @Nullable String phone,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Role role) {}
