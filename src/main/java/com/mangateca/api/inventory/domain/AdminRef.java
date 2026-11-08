package com.mangateca.api.inventory.domain;

import java.util.Objects;
import java.util.UUID;

/** Administrador que hace un ajuste, tomado del access token (research R10). */
public record AdminRef(UUID id, String email) {

	public AdminRef {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(email, "email");
		if (email.isBlank()) {
			throw new IllegalArgumentException("email no puede estar vacío");
		}
	}

}
