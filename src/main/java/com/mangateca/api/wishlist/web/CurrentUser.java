package com.mangateca.api.wishlist.web;

import java.util.UUID;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

/** Identidad del usuario autenticado, tomada solo del {@code sub} del token; nunca del cuerpo ni de la ruta. */
final class CurrentUser {

	private CurrentUser() {
	}

	/** UUID del {@code sub}; ausente o mal formado → 401. */
	static UUID id(Jwt jwt) {
		String subject = jwt.getSubject();
		if (subject == null) {
			throw new InvalidBearerTokenException("El token no identifica a un usuario.");
		}
		try {
			return UUID.fromString(subject);
		}
		catch (IllegalArgumentException ex) {
			throw new InvalidBearerTokenException("El token no identifica a un usuario.");
		}
	}

}
