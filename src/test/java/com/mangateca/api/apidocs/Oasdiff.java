package com.mangateca.api.apidocs;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.output.OutputFrame;
import org.testcontainers.containers.startupcheck.OneShotStartupCheckStrategy;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.utility.DockerImageName;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Feature 026 (FR-010, FR-012, R9, ADR-011): compara dos contratos con oasdiff, ejecutado como contenedor de
 * Testcontainers con una etiqueta fija (sin instalar nada en la maquina del mantenedor).
 *
 * <p>
 * <b>Clasificacion</b> (lista fijada con {@code oasdiff checks changelog} sobre {@value #IMAGE}): un cambio es
 * <em>incompatible</em> si oasdiff lo marca con nivel {@code ERR} (3), <em>mas</em> las reglas que la spec exige y
 * oasdiff no marca como {@code ERR}:
 * <ul>
 * <li>{@code api-path-removed-with-deprecation}, {@code api-removed-with-deprecation}: retirar una operacion aunque
 * este deprecada sigue siendo incompatible dentro de la misma version mayor (FR-012);</li>
 * <li>{@code response-optional-property-removed} y cualquier {@code response-*-property-removed}: eliminar un campo de
 * respuesta (FR-010);</li>
 * <li>{@code request-parameter-removed} (nivel {@code WARN}): eliminar o renombrar un parametro (FR-010);</li>
 * <li>{@code api-security-added}: exigir autenticacion a una operacion que no declaraba seguridad (FR-010).</li>
 * </ul>
 * Anadir o cambiar el rol de una operacion ya sale como {@code ERR} ({@code api-security-scope-added}) y exigir
 * autenticacion a una anonima tambien ({@code api-security-anonymous-access-removed}): no hace falta una comparacion
 * propia de roles. Se ignoran {@code api-version-not-bumped} (compara {@code info.version}, que la publicacion fija) y
 * {@code api-deprecated-sunset-missing} (la politica de deprecacion es {@code x-deprecated-since}, no la fecha de
 * retirada de oasdiff).
 */
final class Oasdiff {

	/** Etiqueta fija: ultima estable publicada hace mas de dos semanas al implementar (>= v1.15.0, R9). */
	static final String IMAGE = "tufin/oasdiff:v1.35.0";

	private static final int ERROR_LEVEL = 3;

	private static final Set<String> IGNORED = Set.of("api-version-not-bumped", "api-deprecated-sunset-missing");

	private static final Set<String> ALSO_INCOMPATIBLE = Set.of("api-path-removed-with-deprecation",
			"api-removed-with-deprecation", "response-optional-property-removed", "request-parameter-removed",
			"api-security-added");

	private static final Pattern RESPONSE_PROPERTY_REMOVED = Pattern.compile("^response-.*property-removed$");

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private Oasdiff() {
	}

	/**
	 * Un cambio entre dos contratos.
	 *
	 * @param id regla de oasdiff
	 * @param level nivel de oasdiff: 1 informativo, 2 aviso, 3 error
	 * @param operation metodo HTTP o {@code null} si no es de una operacion
	 * @param path ruta o {@code null}
	 * @param text descripcion en espanol
	 */
	record Change(String id, int level, String operation, String path, String text) {

		boolean incompatible() {
			return this.level >= ERROR_LEVEL || ALSO_INCOMPATIBLE.contains(this.id)
					|| RESPONSE_PROPERTY_REMOVED.matcher(this.id).matches();
		}

		/** {@code MÉTODO ruta texto}, o solo el texto si el cambio no es de una operacion. */
		String line() {
			if (this.operation == null || this.path == null) {
				return this.text;
			}
			return this.operation + " " + this.path + " " + this.text;
		}

	}

	/** Cambios de {@code revision} respecto de {@code base}, sin los ignorados. */
	static List<Change> changelog(Path base, Path revision) {
		try (GenericContainer<?> container = new GenericContainer<>(DockerImageName.parse(IMAGE))
			.withCopyToContainer(Transferable.of(read(base)), "/specs/base.json")
			.withCopyToContainer(Transferable.of(read(revision)), "/specs/revision.json")
			.withCommand("changelog", "/specs/base.json", "/specs/revision.json", "--format", "json", "--lang", "es")
			.withStartupCheckStrategy(new OneShotStartupCheckStrategy().withTimeout(Duration.ofMinutes(2)))) {
			container.start();
			String output = container.getLogs(OutputFrame.OutputType.STDOUT).trim();
			return parse(output);
		}
	}

	private static byte[] read(Path file) {
		try {
			return java.nio.file.Files.readAllBytes(file);
		}
		catch (java.io.IOException ex) {
			throw new java.io.UncheckedIOException(ex);
		}
	}

	static List<Change> parse(String json) {
		List<Change> changes = new ArrayList<>();
		if (json.isEmpty()) {
			return changes;
		}
		JsonNode array = MAPPER.readTree(json);
		for (JsonNode item : array) {
			String id = item.path("id").asString();
			if (IGNORED.contains(id)) {
				continue;
			}
			changes.add(new Change(id, item.path("level").asInt(), blankToNull(item.path("operation").asString("")),
					blankToNull(item.path("path").asString("")), item.path("text").asString()));
		}
		return List.copyOf(changes);
	}

	private static String blankToNull(String value) {
		return value.isBlank() ? null : value;
	}

}
