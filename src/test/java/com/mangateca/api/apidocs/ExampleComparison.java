package com.mangateca.api.apidocs;

import java.util.Map;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;

/**
 * Feature 026 (R7): compara un ejemplo con la respuesta real. Las fechas y fechas-hora son volatiles (la semilla las
 * fija relativas a {@code now()}); el resto debe ser igual, salvo lo que la {@link Equivalence} declare equivalente
 * (valores capturados por un recorrido).
 */
final class ExampleComparison {

	private static final Pattern TEMPORAL = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}(T[0-9:.]+(Z|[+-]\\d{2}:\\d{2}))?$");

	private ExampleComparison() {
	}

	/** Decide si un valor de texto del ejemplo equivale al de la respuesta real. */
	@FunctionalInterface
	interface Equivalence {

		boolean same(String expected, String actual);

	}

	/** Primer puntero en el que difieren, o {@code null} si coinciden. */
	static String difference(String pointer, JsonNode expected, JsonNode actual, Equivalence equivalence) {
		if (expected.isString() && actual.isString()) {
			String left = expected.asString();
			String right = actual.asString();
			if (left.equals(right) || (TEMPORAL.matcher(left).matches() && TEMPORAL.matcher(right).matches())
					|| equivalence.same(left, right)) {
				return null;
			}
			return describe(pointer, expected, actual);
		}
		if (expected.isObject() && actual.isObject()) {
			for (Map.Entry<String, JsonNode> property : expected.properties()) {
				String child = pointer + "/" + property.getKey();
				if (!actual.has(property.getKey())) {
					return child + " (falta en la respuesta)";
				}
				String difference = difference(child, property.getValue(), actual.get(property.getKey()), equivalence);
				if (difference != null) {
					return difference;
				}
			}
			for (Map.Entry<String, JsonNode> property : actual.properties()) {
				// Un null de la respuesta puede omitirse en el ejemplo: el esquema publicado no admite null en esos
				// campos (p. ej. cancellationReason y refund de una orden sin cancelar).
				if (!expected.has(property.getKey()) && !property.getValue().isNull()) {
					return pointer + "/" + property.getKey() + " (campo de la respuesta ausente del ejemplo)";
				}
			}
			return null;
		}
		if (expected.isArray() && actual.isArray()) {
			if (expected.size() != actual.size()) {
				return (pointer.isEmpty() ? "/" : pointer) + " (esperados " + expected.size() + " elementos, obtenidos "
						+ actual.size() + ")";
			}
			for (int i = 0; i < expected.size(); i++) {
				String difference = difference(pointer + "/" + i, expected.get(i), actual.get(i), equivalence);
				if (difference != null) {
					return difference;
				}
			}
			return null;
		}
		return expected.equals(actual) ? null : describe(pointer, expected, actual);
	}

	private static String describe(String pointer, JsonNode expected, JsonNode actual) {
		return (pointer.isEmpty() ? "/" : pointer) + " (esperado " + expected + ", obtenido " + actual + ")";
	}

}
