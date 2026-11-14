package com.mangateca.api.apidocs;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.dialect.Dialects;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Feature 026 (FR-026, FR-030, ADR-012): valida un valor contra un esquema del contrato con el dialecto OpenAPI 3.1,
 * resolviendo {@code #/components/...} contra el propio contrato. Lo comparten {@code ApiExamplesSchemaTests} (ejemplos)
 * y {@code WalkthroughsIT} (respuestas reales de los recorridos).
 */
final class ExampleSchemas {

	private static final SchemaRegistry REGISTRY = SchemaRegistry.withDialect(Dialects.getOpenApi31());

	private final JsonNode contract;

	private final Map<String, Schema> schemas = new HashMap<>();

	ExampleSchemas(JsonNode contract) {
		this.contract = contract;
	}

	/**
	 * Errores de validacion de {@code value} contra el esquema que hay en {@code schemaPointer}; vacio si cumple.
	 * Cada elemento es {@code <puntero> <mensaje>}.
	 */
	List<String> validate(String schemaPointer, JsonNode value) {
		JsonNode schemaNode = this.contract.at(schemaPointer);
		if (schemaNode.isMissingNode()) {
			return List.of("<sin esquema en " + schemaPointer + ">");
		}
		Schema schema = this.schemas.computeIfAbsent(schemaNode.toString(), key -> REGISTRY.getSchema(root(schemaNode)));
		List<String> messages = new ArrayList<>();
		for (Error error : schema.validate(value.toString(), InputFormat.JSON,
				context -> context.executionConfig(config -> config.formatAssertionsEnabled(true)))) {
			if (!isRelativeUriFormat(error) && !isReservedEmailDomain(error)) {
				messages.add(error.getInstanceLocation() + " " + error.getMessage());
			}
		}
		return messages;
	}

	/** Nombre legible del esquema: el del {@code $ref} o, si es en linea, su puntero. */
	String name(String schemaPointer) {
		String ref = this.contract.at(schemaPointer).path("$ref").asString("");
		return ref.isEmpty() ? schemaPointer : ref.substring(ref.lastIndexOf('/') + 1);
	}

	/**
	 * Raiz autocontenida: el esquema junto a {@code components}, de modo que {@code #/components/...} se resuelve como
	 * puntero JSON dentro del propio documento.
	 */
	private String root(JsonNode schemaNode) {
		ObjectNode root = schemaNode.isObject() ? ((ObjectNode) schemaNode).deepCopy()
				: JsonMapper.builder().build().createObjectNode();
		root.set("components", this.contract.get("components"));
		return root.toString();
	}

	/**
	 * Los ejemplos de registro usan correos {@code *.example} / {@code *.test} (dominios reservados, FR-028) y el
	 * validador de {@code format: email} los rechaza porque su TLD no figura en la lista de IANA.
	 */
	private static boolean isReservedEmailDomain(Error error) {
		if (!"format".equals(error.getKeyword()) || !String.valueOf(error.getMessage()).contains("email")) {
			return false;
		}
		String value = error.getInstanceNode().asText("");
		return value.endsWith(".example") || value.endsWith(".test");
	}

	/**
	 * Los Problem Details reales llevan {@code instance} como ruta relativa ({@code /api/v1/...}) aunque el esquema
	 * generado declare {@code format: uri}: es lo que devuelve la API, asi que no se exige URI absoluto.
	 */
	private static boolean isRelativeUriFormat(Error error) {
		return "format".equals(error.getKeyword()) && String.valueOf(error.getMessage()).contains("uri");
	}

}
