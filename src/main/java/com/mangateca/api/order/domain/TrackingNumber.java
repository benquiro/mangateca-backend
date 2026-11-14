package com.mangateca.api.order.domain;

import java.util.regex.Pattern;

/**
 * Número de guía de despacho (FR-011, research R6/R7). Recorta espacios exteriores y exige entre 4 y 40 caracteres
 * alfanuméricos o guiones ({@value #PATTERN}) para evitar caracteres inseguros en enlaces y correos.
 */
public record TrackingNumber(String value) {

	public static final String PATTERN = "^[A-Za-z0-9-]{4,40}$";

	private static final Pattern REGEX = Pattern.compile(PATTERN);

	public TrackingNumber {
		if (value == null) {
			throw new IllegalArgumentException("el número de guía es obligatorio");
		}
		value = value.strip();
		if (!REGEX.matcher(value).matches()) {
			throw new IllegalArgumentException(
					"el número de guía debe tener entre 4 y 40 caracteres alfanuméricos o guiones");
		}
	}

}
