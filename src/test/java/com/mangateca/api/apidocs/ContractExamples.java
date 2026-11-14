package com.mangateca.api.apidocs;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.JsonNode;

/**
 * Feature 026 (R6, R8): recorre un contrato y devuelve cada ejemplo con su ubicacion y el puntero JSON del esquema
 * que debe cumplir. Los {@code $ref} a {@code components.examples} se resuelven.
 */
final class ContractExamples {

	private static final List<String> HTTP_METHODS = List.of("get", "post", "put", "patch", "delete");

	private static final String EXAMPLE_REF_PREFIX = "#/components/examples/";

	private ContractExamples() {
	}

	/**
	 * Un ejemplo del contrato.
	 *
	 * @param operationId operacion a la que pertenece
	 * @param location {@code request}, el codigo de respuesta (p. ej. {@code 200}) o {@code parameter:<nombre>}
	 * @param name nombre del ejemplo
	 * @param value valor del ejemplo
	 * @param schemaPointer puntero JSON (sin {@code #}) del esquema que describe el valor; puede ser un {@code $ref}
	 */
	record Example(String operationId, String location, String name, JsonNode value, String schemaPointer) {

		/** Forma legible para los mensajes de fallo: {@code operationId/ubicacion/nombre}. */
		String label() {
			return operationId + "/" + location + "/" + name;
		}
	}

	static List<Example> of(JsonNode contract) {
		List<Example> examples = new ArrayList<>();
		for (Map.Entry<String, JsonNode> path : contract.path("paths").properties()) {
			String pathPointer = "/paths/" + escape(path.getKey());
			for (String method : HTTP_METHODS) {
				JsonNode operation = path.getValue().get(method);
				if (operation != null) {
					collect(contract, operation, pathPointer + "/" + method, examples);
				}
			}
		}
		return examples;
	}

	private static void collect(JsonNode contract, JsonNode operation, String pointer, List<Example> examples) {
		String operationId = operation.path("operationId").asString();
		JsonNode requestContent = operation.path("requestBody").path("content");
		for (Map.Entry<String, JsonNode> media : requestContent.properties()) {
			add(contract, operationId, "request", media.getValue().path("examples"),
					pointer + "/requestBody/content/" + escape(media.getKey()) + "/schema", examples);
		}
		for (Map.Entry<String, JsonNode> response : operation.path("responses").properties()) {
			for (Map.Entry<String, JsonNode> media : response.getValue().path("content").properties()) {
				add(contract, operationId, response.getKey(), media.getValue().path("examples"),
						pointer + "/responses/" + response.getKey() + "/content/" + escape(media.getKey()) + "/schema",
						examples);
			}
		}
		JsonNode parameters = operation.path("parameters");
		for (int i = 0; i < parameters.size(); i++) {
			JsonNode parameter = parameters.get(i);
			if (parameter.has("$ref")) {
				continue;
			}
			add(contract, operationId, "parameter:" + parameter.path("name").asString(), parameter.path("examples"),
					pointer + "/parameters/" + i + "/schema", examples);
		}
	}

	private static void add(JsonNode contract, String operationId, String location, JsonNode named,
			String schemaPointer, List<Example> examples) {
		for (Map.Entry<String, JsonNode> entry : named.properties()) {
			JsonNode example = resolve(contract, entry.getValue());
			examples.add(new Example(operationId, location, entry.getKey(), example.path("value"), schemaPointer));
		}
	}

	private static JsonNode resolve(JsonNode contract, JsonNode example) {
		String ref = example.path("$ref").asString("");
		if (ref.startsWith(EXAMPLE_REF_PREFIX)) {
			return contract.at("/components/examples/" + ref.substring(EXAMPLE_REF_PREFIX.length()));
		}
		return example;
	}

	private static String escape(String name) {
		return name.replace("~", "~0").replace("/", "~1");
	}

}
