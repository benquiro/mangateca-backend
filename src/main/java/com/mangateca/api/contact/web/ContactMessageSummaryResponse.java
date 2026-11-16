package com.mangateca.api.contact.web;

import java.time.Instant;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import com.mangateca.api.contact.domain.ContactMessageStatus;

/** Fila del listado de administración: sin el cuerpo del mensaje, que se lee en el detalle. */
public record ContactMessageSummaryResponse(UUID id, String name, String email, String subject,
		ContactMessageStatus status, Instant createdAt, @Nullable Instant handledAt) {
}
