package com.mangateca.api.apidocs;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.mangateca.api.apidocs.Changelog.Entry;
import com.mangateca.api.apidocs.Changelog.Evaluation;
import com.mangateca.api.apidocs.Oasdiff.Change;

/**
 * Feature 026 (FR-010, FR-011, FR-012, SC-005, US4-2): la comparacion de contratos clasifica como incompatible cada caso
 * de FR-010 y como compatible el que solo anade una operacion. Usa fixtures pequenos en
 * {@code src/test/resources/apidocs/compatibility/} y el mismo codigo que publica ({@link Oasdiff}, {@link Changelog}).
 * Requiere Docker (oasdiff corre como contenedor de Testcontainers).
 */
class ApiCompatibilityIT {

	private static final Path FIXTURES = Path.of("src", "test", "resources", "apidocs", "compatibility");

	/** Un caso por requisito de FR-010 y FR-012; todos deben salir incompatibles. */
	private static final List<String> INCOMPATIBLE = List.of("operation-removed", "response-field-removed",
			"parameter-renamed", "parameter-required", "request-field-required", "max-length-reduced", "enum-narrowed",
			"format-changed", "type-changed", "anonymous-requires-auth", "role-required",
			"deprecated-operation-removed");

	@Test
	@DisplayName("FR-010 / FR-012 / SC-005: cada cambio incompatible de la spec se detecta como incompatible")
	void shouldFlagEveryIncompatibleCase() {
		Map<String, List<Change>> undetected = new LinkedHashMap<>();
		for (String name : INCOMPATIBLE) {
			List<Change> changes = changes(name);
			if (changes.stream().noneMatch(Change::incompatible)) {
				undetected.put(name, changes);
			}
		}
		assertThat(undetected).as("revisiones que oasdiff no clasifica como incompatibles").isEmpty();
	}

	@Test
	@DisplayName("FR-009: anadir una operacion es compatible y aparece en Añadido")
	void shouldTreatAnAddedOperationAsCompatible() {
		List<Change> changes = changes("operation-added");
		assertThat(changes).as("cambios").isNotEmpty();
		assertThat(changes).noneMatch(Change::incompatible);
		Evaluation evaluation = Changelog.evaluate(changes, List.of());
		assertThat(evaluation.unacknowledged()).isEmpty();
		assertThat(evaluation.entries()).extracting(Changelog::section).containsOnly(Changelog.ADDED);
		assertThat(Changelog.markdown("1.1.0", "1.0.0", evaluation.entries())).contains("## Añadido")
			.contains("GET /api/v1/series");
	}

	@Test
	@DisplayName("FR-011 / US4-2: un reconocimiento que cubre el cambio lo marca como Incompatible (reconocido)")
	void shouldAcknowledgeAnIncompatibleChange() {
		List<Change> changes = changes("response-field-removed");
		List<Change> incompatible = changes.stream().filter(Change::incompatible).toList();
		assertThat(incompatible).isNotEmpty();

		assertThat(Changelog.evaluate(changes, List.of()).unacknowledged()).containsExactlyElementsOf(incompatible);

		List<String> lines = new ArrayList<>();
		incompatible.forEach(change -> lines.add("- " + change.line() + " — motivo: campo nunca poblado; acordado con frontend."));
		Evaluation evaluation = Changelog.evaluate(changes, lines);
		assertThat(evaluation.unacknowledged()).isEmpty();
		assertThat(evaluation.stale()).isEmpty();
		assertThat(evaluation.acknowledged()).isEqualTo(incompatible.size());
		List<Entry> acknowledged = evaluation.entries().stream().filter(entry -> entry.reason() != null).toList();
		assertThat(acknowledged).extracting(Changelog::section).containsOnly(Changelog.ACKNOWLEDGED);
		String markdown = Changelog.markdown("1.1.0", "1.0.0", evaluation.entries());
		assertThat(markdown).contains("## Incompatible (reconocido)").contains("motivo: campo nunca poblado");
		assertThat(Changelog.html("1.1.0", "1.0.0", evaluation.entries())).contains("<h2>Incompatible (reconocido)</h2>");
	}

	@Test
	@DisplayName("FR-011: un reconocimiento sin motivo no cubre el cambio")
	void shouldRequireAReason() {
		List<Change> changes = changes("operation-removed");
		Change removed = changes.stream().filter(Change::incompatible).findFirst().orElseThrow();
		Evaluation evaluation = Changelog.evaluate(changes, List.of("- " + removed.line()));
		assertThat(evaluation.unacknowledged()).contains(removed);
	}

	@Test
	@DisplayName("FR-011: una linea de reconocimiento sin cambio correspondiente falla")
	void shouldRejectAStaleAcknowledgement() {
		List<Change> changes = changes("operation-added");
		String line = "- GET /api/v1/products removed the optional property 'subtitle' from the response — motivo: obsoleto";
		Evaluation evaluation = Changelog.evaluate(changes, List.of(line));
		assertThat(evaluation.stale()).containsExactly(line);
		assertThat(Changelog.staleMessage(line))
			.isEqualTo("Línea de reconocimiento sin cambio correspondiente: " + line);
	}

	@Test
	@DisplayName("FR-011: el mensaje de publicacion lista un incompatible por linea y dice donde reconocerlos")
	void shouldDescribeUnacknowledgedChanges() {
		List<Change> changes = changes("parameter-required");
		Evaluation evaluation = Changelog.evaluate(changes, List.of());
		String message = Changelog.unacknowledgedMessage("1.0.0", "1.1.0", evaluation.unacknowledged());
		assertThat(message).startsWith("Cambios incompatibles sin reconocer respecto a 1.0.0:\n- GET /api/v1/products")
			.endsWith("Resolverlos o reconocerlos en docs/api/acknowledgements/1.1.0.md");
	}

	@Test
	@DisplayName("US4: dos contratos iguales no tienen cambios")
	void shouldFindNoChangesBetweenEqualContracts() {
		assertThat(Oasdiff.changelog(FIXTURES.resolve("base.json"), FIXTURES.resolve("base.json"))).isEmpty();
	}

	private static List<Change> changes(String revision) {
		return Oasdiff.changelog(FIXTURES.resolve("base.json"), FIXTURES.resolve(revision + ".json"));
	}

}
