package com.mangateca.api.order.web;

import java.util.UUID;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Identidad del usuario desde el access token (research R4 de la 007 y R11 de la 008): {@code sub} con su UUID y el
 * claim {@code email}. Un valor ausente o mal formado responde 401 ({@link OrderTokenException}). La identidad nunca
 * viene del cuerpo ni de la ruta.
 */
final class TokenClaims {

	private static final String EMAIL_CLAIM = "email";

	private TokenClaims() {
	}

	/** UUID del {@code sub}; ausente o mal formado → 401. */
	static UUID subject(Jwt jwt) {
		String subject = jwt.getSubject();
		if (subject == null) {
			throw new OrderTokenException();
		}
		try {
			return UUID.fromString(subject);
		}
		catch (IllegalArgumentException ex) {
			throw new OrderTokenException();
		}
	}

	/** Claim {@code email}; ausente o en blanco → 401. */
	static String email(Jwt jwt) {
		String email = jwt.getClaimAsString(EMAIL_CLAIM);
		if (email == null || email.isBlank()) {
			throw new OrderTokenException();
		}
		return email;
	}

}
