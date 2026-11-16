package com.mangateca.api.contact.web;

import java.time.Instant;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import com.mangateca.api.contact.domain.ContactMessageStatus;

/** Mensaje de contacto completo, tal como lo ve el administrador. */
public record ContactMessageResponse(UUID id, String name, String email, String subject, String message,
		ContactMessageStatus status, Instant createdAt, @Nullable Instant handledAt) {
}
