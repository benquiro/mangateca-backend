package com.mangateca.api.catalog.domain;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Texto de búsqueda interpretado: texto recortado con espacios internos colapsados, palabras no vacías y un posible
 * ISBN válido si el texto completo tiene forma de ISBN.
 */
public record SearchText(String text, List<String> words, Optional<Isbn> isbn) {

	private static final Pattern ISBN_SHAPE = Pattern.compile("^([0-9]{9}[0-9X]|[0-9]{13})$");

	private static final Pattern WHITESPACE = Pattern.compile("\\s+");

	public SearchText {
		if (text == null || text.isBlank()) {
			throw new IllegalArgumentException("text must not be blank");
		}
		if (words == null || words.isEmpty()) {
			throw new IllegalArgumentException("words must not be empty");
		}
		words = List.copyOf(words);
		isbn = Objects.requireNonNull(isbn, "isbn must not be null");
	}

	/**
	 * Interpreta el texto de búsqueda; devuelve vacío cuando es nulo o solo contiene espacios.
	 */
	public static Optional<SearchText> parse(@Nullable String raw) {
		if (raw == null || raw.isBlank()) {
			return Optional.empty();
		}
		String collapsed = WHITESPACE.matcher(raw.strip()).replaceAll(" ");
		if (collapsed.isEmpty()) {
			return Optional.empty();
		}
		List<String> words = List.of(WHITESPACE.split(collapsed));
		return Optional.of(new SearchText(collapsed, words, isbnOf(collapsed)));
	}

	/**
	 * ISBN buscado si el texto, sin guiones ni espacios y en mayúsculas, tiene forma de ISBN. Un ISBN con dígito
	 * verificador inválido no puede existir en la base, así que simplemente no aporta coincidencia.
	 */
	private static Optional<Isbn> isbnOf(String text) {
		String normalized = Isbn.normalize(text);
		if (!ISBN_SHAPE.matcher(normalized).matches()) {
			return Optional.empty();
		}
		return Isbn.parse(normalized);
	}

}
