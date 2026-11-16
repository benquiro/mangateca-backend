package com.mangateca.api.newsletter.web;

import java.time.Instant;
import java.util.UUID;

/** Suscripción confirmada, tal como la ve el administrador. */
public record NewsletterSubscriptionResponse(UUID id, String email, Instant confirmedAt) {
}
