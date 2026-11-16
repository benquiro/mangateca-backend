package com.mangateca.api.catalog.domain;

import org.jspecify.annotations.Nullable;

/** Reglas compartidas de la ficha pública de autores y editoriales (texto ≤ 2.000 e imagen https). */
final class ClassificationProfile {

	static final int TEXT_MAX_LENGTH = 2000;

	private ClassificationProfile() {
	}

	/** Texto opcional: se recorta y, si queda vacío, se guarda como ausente. */
	static @Nullable String text(@Nullable String value) {
		if (value == null) {
			return null;
		}
		String stripped = value.strip();
		if (stripped.isEmpty()) {
			return null;
		}
		if (stripped.length() > TEXT_MAX_LENGTH) {
			throw new IllegalArgumentException("text must not exceed " + TEXT_MAX_LENGTH + " characters");
		}
		return stripped;
	}

	/** Imagen opcional: misma longitud y expresión que {@code Product.COVER_URL_*}. */
	static @Nullable String imageUrl(@Nullable String value) {
		if (value == null) {
			return null;
		}
		if (value.length() > Product.COVER_URL_MAX_LENGTH || !value.matches(Product.COVER_URL_REGEX)) {
			throw new IllegalArgumentException("imageUrl is invalid");
		}
		return value;
	}

}
