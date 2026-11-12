package com.mangateca.api.platform.observability;

import java.util.UUID;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * Identificador de correlacion de una peticion ({@code X-Request-Id}). Solo se acepta un valor
 * recibido si cumple {@code [A-Za-z0-9._-]{1,64}}; cualquier otro se sustituye por un UUID v4.
 */
public final class CorrelationId {

	/** Cabecera HTTP de peticion y respuesta. */
	public static final String HEADER = "X-Request-Id";

	/** Clave del MDC de SLF4J. */
	public static final String MDC_KEY = "requestId";

	/** Atributo de peticion que lleva el identificador resuelto. */
	public static final String REQUEST_ATTRIBUTE = "com.mangateca.api.requestId";

	private static final Pattern VALID = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");

	private CorrelationId() {
	}

	/** Indica si el valor recibido es un identificador aceptable. */
	public static boolean isValid(@Nullable String value) {
		return value != null && VALID.matcher(value).matches();
	}

	/** Genera un identificador nuevo (UUID v4). */
	public static String generate() {
		return UUID.randomUUID().toString();
	}

	/** Devuelve el valor recibido si es valido y, si no, uno generado. Nunca lanza. */
	public static String resolve(@Nullable String received) {
		return (received != null && isValid(received)) ? received : generate();
	}

}
