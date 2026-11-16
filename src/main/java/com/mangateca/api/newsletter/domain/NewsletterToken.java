package com.mangateca.api.newsletter.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Credencial opaca de confirmación o de baja (research R14): 32 bytes de {@link SecureRandom} en Base64-URL sin
 * relleno. Viaja solo en el correo; la base de datos guarda únicamente su SHA-256 hexadecimal.
 *
 * @param value credencial en claro, que nunca se persiste ni se registra
 * @param hash SHA-256 hexadecimal (64 caracteres) de la credencial
 */
public record NewsletterToken(String value, String hash) {

	private static final int TOKEN_BYTES = 32;

	private static final SecureRandom RANDOM = new SecureRandom();

	/** Credencial nueva con su hash. */
	public static NewsletterToken generate() {
		byte[] bytes = new byte[TOKEN_BYTES];
		RANDOM.nextBytes(bytes);
		String value = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		return new NewsletterToken(value, hash(value));
	}

	/** SHA-256 hexadecimal de una credencial presentada, sea cual sea su forma. */
	public static String hash(String value) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 no disponible", ex);
		}
	}

	/** Nunca expone la credencial en claro. */
	@Override
	public String toString() {
		return "NewsletterToken[hash=" + this.hash + "]";
	}

}
