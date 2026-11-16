package com.mangateca.api.contact.web;

import java.time.Instant;
import java.util.UUID;

import com.mangateca.api.contact.domain.ContactMessageStatus;

/** Acuse del envío: no devuelve los datos que el visitante acaba de escribir. */
public record ContactMessageReceiptResponse(UUID id, ContactMessageStatus status, Instant createdAt) {
}
