package com.mangateca.api.platform.observability;

import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.test.system.CapturedOutput;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Parsea las lineas JSON ECS de la salida capturada y lee campos planos o anidados por ruta con puntos. */
final class LogLines {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private LogLines() {
	}

	static List<JsonNode> parse(CapturedOutput output) {
		List<JsonNode> lines = new ArrayList<>();
		for (String line : output.getAll().split("\\R")) {
			String trimmed = line.trim();
			if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
				try {
					lines.add(MAPPER.readTree(trimmed));
				}
				catch (RuntimeException ex) {
					// linea que no es JSON valido: se ignora
				}
			}
		}
		return lines;
	}

	/** Campo plano {@code a.b} o anidado {@code a -> b}; {@code null} si no existe. */
	static @Nullable String field(JsonNode line, String path) {
		JsonNode flat = line.get(path);
		if (flat != null && !flat.isNull()) {
			return flat.asString();
		}
		JsonNode current = line;
		for (String part : path.split("\\.")) {
			current = current.get(part);
			if (current == null || current.isNull()) {
				return null;
			}
		}
		return (current.isObject() || current.isArray()) ? null : current.asString();
	}

	static List<JsonNode> withRequestId(CapturedOutput output, String requestId) {
		return parse(output).stream().filter(line -> requestId.equals(field(line, "requestId"))).toList();
	}

	static List<JsonNode> fromLogger(CapturedOutput output, String logger) {
		return parse(output).stream().filter(line -> logger.equals(field(line, "log.logger"))).toList();
	}

}
