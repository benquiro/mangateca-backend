package com.mangateca.api.order.domain;

import java.util.UUID;

/**
 * Administrador autor de un cambio de estado (research R6): {@code sub} y correo del token en el momento del cambio.
 * Ambos obligatorios; correo no en blanco y de como máximo {@value #MAX_EMAIL_LENGTH} caracteres.
 */
public record AdminActor(UUID id, String email) {

	public static final int MAX_EMAIL_LENGTH = 254;

	public AdminActor {
		if (id == null) {
			throw new IllegalArgumentException("el administrador es obligatorio");
		}
		if (email == null || email.isBlank() || email.length() > MAX_EMAIL_LENGTH) {
			throw new IllegalArgumentException("el correo del administrador es obligatorio y tiene un máximo de 254 caracteres");
		}
	}

}
