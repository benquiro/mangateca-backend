package com.mangateca.api.apidocs;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.mangateca.api.apidocs.ContractExamples.Example;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Feature 026 (FR-017, FR-026, ADR-012): cada ejemplo del contrato publico cumple el esquema de su peticion,
 * respuesta o parametro. Valida con el dialecto OpenAPI 3.1 resolviendo {@code #/components/schemas/X} contra el
 * propio contrato.
 */
class ApiExamplesSchemaTests {

	private static final Path CONTRACT = Path.of("docs", "api", "openapi.json");

	private static JsonNode contract;

	private static List<Example> examples;

	@BeforeAll
	static void loadContract() throws IOException {
		JsonNode full = JsonMapper.builder().build().readTree(Files.readString(CONTRACT, StandardCharsets.UTF_8));
		contract = ContractProjection.publicContract(full, "1.0.0");
		examples = ContractExamples.of(contract);
	}

	@Test
	@DisplayName("FR-026: cada ejemplo cumple el esquema de su peticion, respuesta o parametro")
	void shouldValidateEveryExampleAgainstItsSchema() {
		assertThat(examples).as("ejemplos del contrato público").isNotEmpty();
		List<String> failures = new ArrayList<>();
		ExampleSchemas validator = new ExampleSchemas(contract);
		for (Example example : examples) {
			failures.addAll(validate(example, validator));
		}
		assertThat(failures).as("Ejemplos que no cumplen su esquema (%d)", failures.size()).isEmpty();
	}

	@Test
	@DisplayName("FR-017: el ejemplo de respuesta 2xx de una operacion con ejemplos de peticion lleva el nombre de uno de ellos")
	void shouldNameSuccessExamplesAfterTheirRequests() {
		Map<String, Set<String>> requestNames = new LinkedHashMap<>();
		for (Example example : examples) {
			if ("request".equals(example.location())) {
				requestNames.computeIfAbsent(example.operationId(), key -> new LinkedHashSet<>()).add(example.name());
			}
		}
		List<String> orphans = new ArrayList<>();
		for (Example example : examples) {
			Set<String> names = requestNames.get(example.operationId());
			if (names != null && example.location().startsWith("2") && !names.contains(example.name())) {
				orphans.add(example.label() + ": no corresponde a ningún ejemplo de petición " + names);
			}
		}
		assertThat(orphans).as("Ejemplos de respuesta sin su petición").isEmpty();
	}

	private static List<String> validate(Example example, ExampleSchemas validator) {
		List<String> errors = validator.validate(example.schemaPointer(), example.value());
		if (errors.isEmpty()) {
			return List.of();
		}
		return List.of("Ejemplo " + example.label() + " no cumple " + validator.name(example.schemaPointer()) + ": "
				+ String.join("; ", errors));
	}

}
