package com.mangateca.api.order.web;

import com.mangateca.api.identity.AccountEmails;
import java.util.UUID;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Identidad del usuario desde el access token (research R4 de la 007, R11 de la 008 y H29): {@code sub} con su UUID
 * y resolución de correo actual mediante {@link AccountEmails}. Un valor ausente, mal formado o perteneciente a una
 * cuenta inexistente/bloqueada responde 401 ({@link OrderTokenException}). La identidad nunca viene del cuerpo ni de la
 * ruta.
 */
final class TokenClaims {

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

	/** Correo vigente de la cuenta habilitada asociada a {@code sub}; ausente o deshabilitada → 401 (H29). */
	static String resolveEmail(UUID userId, AccountEmails accountEmails) {
		return accountEmails.findEnabledEmailById(userId).orElseThrow(OrderTokenException::new);
	}

}
