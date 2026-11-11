package com.mangateca.api.order.domain;

/**
 * Nota de un cambio de estado hecho por un administrador (FR-003, FR-011). Se recorta con {@link String#strip()};
 * vacía o de más de {@value #MAX_LENGTH} caracteres → {@link IllegalArgumentException}. Nunca se registra en logs.
 */
public record StatusNote(String value) {

	public static final int MAX_LENGTH = 500;

	public StatusNote {
		if (value == null) {
			throw new IllegalArgumentException("la nota es obligatoria");
		}
		value = value.strip();
		if (value.isEmpty() || value.length() > MAX_LENGTH) {
			throw new IllegalArgumentException("la nota debe tener entre 1 y 500 caracteres");
		}
	}

}
