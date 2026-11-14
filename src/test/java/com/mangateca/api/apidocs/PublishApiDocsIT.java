package com.mangateca.api.apidocs;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.apidocs.Changelog.Entry;
import com.mangateca.api.apidocs.Changelog.Evaluation;
import com.mangateca.api.apidocs.PublishedVersions.PublishedVersion;
import com.mangateca.api.apidocs.PublishedVersions.VersionIndex;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Feature 026 (FR-006..FR-009, FR-013, FR-031): publica una version de la documentacion. Deshabilitado salvo con
 * {@code -Dmangateca.apidocs.publish=X.Y.Z}; lo ejecuta {@code scripts/publish-api-docs.sh} despues de
 * {@code ./mvnw verify}.
 *
 * <p>
 * Escribe todo en un directorio temporal y solo al final lo mueve al destino, asi que un fallo no deja archivos a
 * medias: {@code docs/api/} por defecto, o el directorio de {@code -Dmangateca.apidocs.output=<dir>} para una
 * <em>publicacion de prueba</em> (parte de una copia de {@code published/} y {@code admin/}, nunca escribe en
 * {@code docs/api/} ni exige arbol limpio).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "springdoc.paths-to-exclude=/api/v1/probes/**")
@AutoConfigureRestTestClient
@Import(TestcontainersConfiguration.class)
@EnabledIfSystemProperty(named = PublishApiDocsIT.PUBLISH_PROPERTY, matches = ".+")
class PublishApiDocsIT {

	static final String PUBLISH_PROPERTY = "mangateca.apidocs.publish";

	static final String OUTPUT_PROPERTY = "mangateca.apidocs.output";

	private static final JsonMapper MAPPER = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

	@Autowired
	private RestTestClient client;

	@Test
	@DisplayName("FR-006: publica la version indicada con su contrato publico, el de administracion y el indice")
	void shouldPublishTheRequestedVersion() throws IOException {
		String version = System.getProperty(PUBLISH_PROPERTY);
		String output = System.getProperty(OUTPUT_PROPERTY);
		Path destination = (output == null || output.isBlank()) ? PublishedVersions.API_DIRECTORY : Path.of(output);
		boolean trial = destination != PublishedVersions.API_DIRECTORY;

		// FR-031: el contrato versionado es el que genera la API; si no, hay que regenerarlo antes de publicar.
		ObjectNode generated = generated();
		JsonNode versioned = MAPPER.readTree(Files.readString(PublishedVersions.API_DIRECTORY.resolve("openapi.json"),
				StandardCharsets.UTF_8));
		assertThat(generated)
			.as("El documento publicado difiere de docs/api/openapi.json. Regenerar con: "
					+ "./mvnw test -Dtest=OpenApiContractIT -Dmangateca.openapi.update=true")
			.isEqualTo(versioned);

		if (trial) {
			copyIfPresent(PublishedVersions.API_DIRECTORY.resolve(PublishedVersions.PUBLISHED), destination.resolve(PublishedVersions.PUBLISHED));
			copyIfPresent(PublishedVersions.API_DIRECTORY.resolve(PublishedVersions.ADMIN), destination.resolve(PublishedVersions.ADMIN));
		}
		VersionIndex previous = PublishedVersions.read(destination);
		PublishedVersions.validateIdentifier(version);
		// Falla antes de escribir nada si la version ya esta publicada o no es mayor que la ultima.
		previous.with(new PublishedVersion(version, "", "", "", "", false, 0));
		boolean initial = previous.versions().isEmpty();

		Path staging = Files.createTempDirectory("apidocs-publish-");
		try {
			Path published = staging.resolve(PublishedVersions.PUBLISHED).resolve(version);
			Path admin = staging.resolve(PublishedVersions.ADMIN).resolve(version);
			Files.createDirectories(published);
			Files.createDirectories(admin);
			write(published.resolve(PublishedVersions.OPENAPI_FILE), ContractProjection.publicContract(generated, version));
			write(admin.resolve(PublishedVersions.OPENAPI_FILE), ContractProjection.adminContract(generated, version));
			Path contract = published.resolve(PublishedVersions.OPENAPI_FILE);
			List<Entry> entries = List.of();
			int acknowledged = 0;
			if (initial) {
				System.out.println("Versión inicial: sin comparación de compatibilidad");
			}
			else {
				// FR-010 / FR-011: comparar con la ultima version publicada; un incompatible sin reconocer detiene todo.
				String last = previous.latest();
				Path base = destination.resolve(PublishedVersions.PUBLISHED).resolve(last).resolve(PublishedVersions.OPENAPI_FILE);
				Path acknowledgements = PublishedVersions.API_DIRECTORY.resolve("acknowledgements").resolve(version + ".md");
				List<String> lines = Files.exists(acknowledgements) ? Files.readAllLines(acknowledgements, StandardCharsets.UTF_8)
						: List.of();
				Evaluation evaluation = Changelog.evaluate(Oasdiff.changelog(base, contract), lines);
				assertThat(evaluation.unacknowledged())
					.as(Changelog.unacknowledgedMessage(last, version, evaluation.unacknowledged()))
					.isEmpty();
				assertThat(evaluation.stale()).as(evaluation.stale().isEmpty() ? "" : Changelog.staleMessage(evaluation.stale().get(0)))
					.isEmpty();
				entries = evaluation.entries();
				acknowledged = evaluation.acknowledged();
			}
			String previousVersion = initial ? null : previous.latest();
			Files.writeString(published.resolve(PublishedVersions.CHANGELOG_FILE),
					Changelog.markdown(version, previousVersion, entries), StandardCharsets.UTF_8);
			Files.writeString(published.resolve(PublishedVersions.CHANGELOG_HTML_FILE),
					Changelog.html(version, previousVersion, entries), StandardCharsets.UTF_8);

			PublishedVersion added = new PublishedVersion(version, LocalDate.now().toString(),
					PublishedVersions.sha256(published.resolve(PublishedVersions.OPENAPI_FILE)),
					PublishedVersions.sha256(published.resolve(PublishedVersions.CHANGELOG_FILE)),
					PublishedVersions.sha256(published.resolve(PublishedVersions.CHANGELOG_HTML_FILE)), initial, acknowledged);
			PublishedVersions.write(staging, previous.with(added));

			move(staging, destination);
		}
		finally {
			delete(staging);
		}
		System.out.println("Versión " + version + " publicada en " + destination.toAbsolutePath()
				+ (trial ? " (publicación de prueba: docs/api/ no cambia)" : ""));
	}

	private ObjectNode generated() {
		EntityExchangeResult<String> result = this.client.get().uri("/v3/api-docs").exchange().returnResult(String.class);
		assertThat(result.getStatus().value()).isEqualTo(200);
		ObjectNode document = (ObjectNode) MAPPER.readTree(result.getResponseBody());
		document.remove("servers");
		return document;
	}

	private static void write(Path file, JsonNode contract) throws IOException {
		Files.writeString(file, MAPPER.writeValueAsString(contract) + System.lineSeparator(), StandardCharsets.UTF_8);
	}

	/** Mueve {@code published/}, {@code admin/} y el indice del directorio temporal al destino. */
	private static void move(Path staging, Path destination) throws IOException {
		List<Path> files = new ArrayList<>();
		try (Stream<Path> walk = Files.walk(staging)) {
			walk.filter(Files::isRegularFile).forEach(files::add);
		}
		for (Path file : files) {
			Path target = destination.resolve(staging.relativize(file).toString());
			Files.createDirectories(target.getParent());
			Files.move(file, target, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	private static void copyIfPresent(Path source, Path target) throws IOException {
		if (!Files.exists(source)) {
			return;
		}
		try (Stream<Path> walk = Files.walk(source)) {
			for (Path file : walk.toList()) {
				Path copy = target.resolve(source.relativize(file).toString());
				if (Files.isDirectory(file)) {
					Files.createDirectories(copy);
				}
				else {
					Files.createDirectories(copy.getParent());
					Files.copy(file, copy, StandardCopyOption.REPLACE_EXISTING);
				}
			}
		}
	}

	private static void delete(Path directory) {
		try (Stream<Path> walk = Files.walk(directory)) {
			walk.sorted(Comparator.reverseOrder()).forEach(path -> {
				try {
					Files.deleteIfExists(path);
				}
				catch (IOException ex) {
					throw new UncheckedIOException(ex);
				}
			});
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

}
