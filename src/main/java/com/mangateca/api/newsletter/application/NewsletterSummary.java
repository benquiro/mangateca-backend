package com.mangateca.api.newsletter.application;

/** Resumen estadístico de suscripciones al boletín (punto 17). */
public record NewsletterSummary(long activeCount, long signupsLast30Days, long unsubscribesLast30Days) {
}
