package com.mangateca.api.contact.web;

import jakarta.validation.constraints.NotNull;
import org.jspecify.annotations.Nullable;

/** Cuerpo de {@code updateContactMessageStatus}: {@code HANDLED} atiende el mensaje y {@code PENDING} lo reabre. */
public record ContactMessageStatusRequest(@NotNull(message = "El estado es obligatorio") @Nullable Target status) {

	/** Estados a los que se puede mover un mensaje. */
	public enum Target {

		HANDLED, PENDING

	}

}
