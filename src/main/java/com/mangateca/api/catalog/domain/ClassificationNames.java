package com.mangateca.api.catalog.domain;

import org.jspecify.annotations.Nullable;

final class ClassificationNames {

	private ClassificationNames() {
	}

	static String require(@Nullable String value, int maxLength) {
		if (value == null) {
			throw new IllegalArgumentException("value must not be null");
		}
		String stripped = value.strip();
		if (stripped.isEmpty()) {
			throw new IllegalArgumentException("value must not be blank");
		}
		if (stripped.length() > maxLength) {
			throw new IllegalArgumentException("value must not exceed " + maxLength + " characters");
		}
		return stripped;
	}

}
