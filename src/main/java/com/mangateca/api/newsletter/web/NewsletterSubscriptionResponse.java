package com.mangateca.api.newsletter.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Suscripción al boletín en la administración (punto 15). */
public record NewsletterSubscriptionResponse(UUID id,
		@Schema(nullable = true) @JsonInclude(JsonInclude.Include.ALWAYS) @Nullable String email,
		NewsletterAdminStatus status, Instant createdAt,
		@Schema(nullable = true) @JsonInclude(JsonInclude.Include.ALWAYS) @Nullable Instant confirmedAt,
		@Schema(nullable = true) @JsonInclude(JsonInclude.Include.ALWAYS) @Nullable Instant unsubscribedAt) {
}
