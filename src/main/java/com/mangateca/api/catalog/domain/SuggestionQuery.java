package com.mangateca.api.catalog.domain;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

/**
 * Construye la {@code tsquery} de las sugerencias (R7): normaliza el texto sin mayúsculas ni tildes, lo reduce a
 * caracteres de palabra y une cada palabra como prefijo ({@code w1:* & w2:*}). Nunca llegan operadores del usuario.
 */
public final class SuggestionQuery {

	/** Caracteres útiles mínimos para consultar; con menos no se toca la base de datos. */
	public static final int MIN_USEFUL_CHARACTERS = 2;

	private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}+");

	private static final Pattern NON_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");

	private SuggestionQuery() {
	}

	/** La {@code tsquery} de prefijos, o vacío si el texto tiene menos de 2 caracteres útiles. */
	public static Optional<String> parse(@Nullable String raw) {
		if (raw == null) {
			return Optional.empty();
		}
		String folded = COMBINING_MARKS.matcher(Normalizer.normalize(raw, Normalizer.Form.NFD)).replaceAll("");
		String[] words = Arrays.stream(NON_WORD.split(folded.toLowerCase(Locale.ROOT)))
			.filter(word -> !word.isEmpty())
			.toArray(String[]::new);
		int useful = Arrays.stream(words).mapToInt(String::length).sum();
		if (useful < MIN_USEFUL_CHARACTERS) {
			return Optional.empty();
		}
		return Optional.of(Arrays.stream(words).map(word -> word + ":*").collect(Collectors.joining(" & ")));
	}

}
