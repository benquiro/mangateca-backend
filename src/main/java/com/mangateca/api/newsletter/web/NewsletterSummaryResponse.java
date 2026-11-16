package com.mangateca.api.newsletter.web;

import io.swagger.v3.oas.annotations.media.Schema;

/** Resumen estadístico de suscripciones al boletín (punto 17). */
@Schema(name = "NewsletterSummaryResponse",
		requiredProperties = { "activeCount", "signupsLast30Days", "unsubscribesLast30Days" })
public record NewsletterSummaryResponse(long activeCount, long signupsLast30Days, long unsubscribesLast30Days) {
}
