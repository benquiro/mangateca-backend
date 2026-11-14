package com.mangateca.api.order.domain;

import java.util.Objects;

/**
 * Transportistas chilenos admitidos para el despacho (FR-010, research R6).
 *
 * <p>Plantillas verificadas contra los portales públicos de seguimiento el 2026-11-14: {@code centrodeayuda.chilexpress.cl},
 * {@code starken.cl/seguimiento}, {@code correos.cl/web/guest/seguimiento-en-linea} y {@code blue.cl}.
 */
public enum Carrier {

	CHILEXPRESS("Chilexpress", "https://centrodeayuda.chilexpress.cl/seguimiento/%s"),
	STARKEN("Starken", "https://www.starken.cl/seguimiento?codigo=%s"),
	CORREOS_CHILE("Correos de Chile", "https://www.correos.cl/web/guest/seguimiento-en-linea?codigos=%s"),
	BLUE_EXPRESS("Blue Express", "https://www.blue.cl/seguimiento/?n_seguimiento=%s");

	private final String displayName;

	private final String trackingUrlTemplate;

	Carrier(String displayName, String trackingUrlTemplate) {
		this.displayName = displayName;
		this.trackingUrlTemplate = trackingUrlTemplate;
	}

	public String displayName() {
		return displayName;
	}

	/** Enlace público de seguimiento con la guía validada; {@link TrackingNumber} garantiza caracteres seguros en URL. */
	public String trackingUrl(TrackingNumber trackingNumber) {
		Objects.requireNonNull(trackingNumber, "trackingNumber");
		return trackingUrlTemplate.formatted(trackingNumber.value());
	}

}
