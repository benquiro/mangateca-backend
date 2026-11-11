package com.mangateca.api.order.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import org.jspecify.annotations.Nullable;

/**
 * Dirección de envío copiada en la orden (FR-007, research R13). Recorta los espacios externos; el dato adicional vacío
 * queda nulo. Sin formato de teléfono ni catálogo de regiones o comunas.
 */
@Embeddable
public record ShippingAddress(@Column(name = "ship_recipient", nullable = false, length = MAX_RECIPIENT) String recipient,
		@Column(name = "ship_street", nullable = false, length = MAX_STREET) String street,
		@Column(name = "ship_additional_info", length = MAX_ADDITIONAL_INFO) @Nullable String additionalInfo,
		@Column(name = "ship_commune", nullable = false, length = MAX_COMMUNE) String commune,
		@Column(name = "ship_region", nullable = false, length = MAX_REGION) String region,
		@Column(name = "ship_phone", nullable = false, length = MAX_PHONE) String phone) {

	public static final int MAX_RECIPIENT = 100;

	public static final int MAX_STREET = 150;

	public static final int MAX_ADDITIONAL_INFO = 150;

	public static final int MAX_COMMUNE = 80;

	public static final int MAX_REGION = 80;

	public static final int MAX_PHONE = 20;

	public ShippingAddress {
		recipient = required(recipient, MAX_RECIPIENT, "el destinatario es obligatorio y tiene un máximo de 100 caracteres");
		street = required(street, MAX_STREET, "la calle es obligatoria y tiene un máximo de 150 caracteres");
		additionalInfo = optional(additionalInfo, MAX_ADDITIONAL_INFO,
				"el dato adicional tiene un máximo de 150 caracteres");
		commune = required(commune, MAX_COMMUNE, "la comuna es obligatoria y tiene un máximo de 80 caracteres");
		region = required(region, MAX_REGION, "la región es obligatoria y tiene un máximo de 80 caracteres");
		phone = required(phone, MAX_PHONE, "el teléfono es obligatorio y tiene un máximo de 20 caracteres");
	}

	private static String required(@Nullable String value, int max, String message) {
		String stripped = optional(value, max, message);
		if (stripped == null) {
			throw new IllegalArgumentException(message);
		}
		return stripped;
	}

	private static @Nullable String optional(@Nullable String value, int max, String message) {
		if (value == null) {
			return null;
		}
		String stripped = value.strip();
		if (stripped.isEmpty()) {
			return null;
		}
		if (stripped.length() > max) {
			throw new IllegalArgumentException(message);
		}
		return stripped;
	}

}
