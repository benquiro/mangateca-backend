package com.mangateca.api.cart.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * Credencial opaca de un carrito de invitado (research R12): 32 bytes de {@link SecureRandom} en Base64-URL sin relleno
 * (43 caracteres). Solo se devuelve en la creación; la base de datos guarda únicamente su SHA-256 en hexadecimal.
 *
 * @param value credencial en claro, que nunca se persiste ni se registra
 * @param hash SHA-256 hexadecimal (64 caracteres) de la credencial
 */
public record GuestCartToken(String value, String hash) {

	/** Longitud de la credencial: 32 bytes en Base64-URL sin relleno. */
	public static final int LENGTH = 43;

	private static final int TOKEN_BYTES = 32;

	private static final Pattern FORMAT = Pattern.compile("[A-Za-z0-9_-]{" + LENGTH + "}");

	private static final SecureRandom RANDOM = new SecureRandom();

	/** Credencial nueva con su hash. */
	public static GuestCartToken generate() {
		byte[] bytes = new byte[TOKEN_BYTES];
		RANDOM.nextBytes(bytes);
		String value = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		return new GuestCartToken(value, hash(value));
	}

	/** {@code true} si el texto tiene la forma de una credencial (43 caracteres Base64-URL). */
	public static boolean isWellFormed(String value) {
		return FORMAT.matcher(value).matches();
	}

	/** SHA-256 hexadecimal de la credencial presentada. */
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
		return "GuestCartToken[hash=" + this.hash + "]";
	}

}
