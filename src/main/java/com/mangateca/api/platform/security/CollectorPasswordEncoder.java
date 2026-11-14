package com.mangateca.api.platform.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import org.jspecify.annotations.Nullable;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Codificador exclusivo de la credencial del recolector de metricas. Esa contrasena es un secreto de alta
 * entropia que llega por variable de entorno y solo vive en memoria (nunca se persiste), asi que un hash
 * lento no aporta proteccion y si haria que cada <em>scrape</em>, o cada peticion con cualquier cabecera
 * Basic, consumiera un hash de coste alto. Compara el SHA-256 en tiempo constante. Las contrasenas de
 * usuario siguen con el {@code PasswordEncoder} delegante de la aplicacion.
 */
final class CollectorPasswordEncoder implements PasswordEncoder {

	@Override
	public String encode(@Nullable CharSequence rawPassword) {
		return HexFormat.of().formatHex(sha256((rawPassword == null) ? "" : rawPassword));
	}

	@Override
	public boolean matches(@Nullable CharSequence rawPassword, @Nullable String encodedPassword) {
		if (rawPassword == null || encodedPassword == null) {
			return false;
		}
		return MessageDigest.isEqual(encode(rawPassword).getBytes(StandardCharsets.US_ASCII),
				encodedPassword.getBytes(StandardCharsets.US_ASCII));
	}

	private static byte[] sha256(CharSequence value) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(value.toString().getBytes(StandardCharsets.UTF_8));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 no disponible", ex);
		}
	}

}
