package com.mangateca.api.apidocs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.mangateca.api.apidocs.PublishedVersions.PublishedVersion;
import com.mangateca.api.apidocs.PublishedVersions.VersionIndex;
import tools.jackson.databind.json.JsonMapper;

/**
 * Feature 026 (FR-007, FR-008, data-model §5): las versiones publicadas son inmutables. Falla si un archivo publicado
 * no coincide con su hash, si falta una version, si se repite un identificador o si la vigente no es la mayor.
 * Sin versiones publicadas todavia, pasa.
 */
class PublishedVersionsTests {

	private static final Path API = PublishedVersions.API_DIRECTORY;

	@Test
	@DisplayName("FR-007 / FR-008: las versiones publicadas son validas, unicas, descendentes y con la vigente a la cabeza")
	void shouldKeepAConsistentIndex() throws IOException {
		VersionIndex index = PublishedVersions.read(API);
		if (index.versions().isEmpty()) {
			return;
		}
		Set<String> seen = new HashSet<>();
		for (PublishedVersion version : index.versions()) {
			PublishedVersions.validateIdentifier(version.version());
			assertThat(seen.add(version.version())).as("versión repetida %s", version.version()).isTrue();
		}
		for (int i = 1; i < index.versions().size(); i++) {
			assertThat(PublishedVersions.compare(index.versions().get(i - 1).version(), index.versions().get(i).version()))
				.as("orden descendente entre %s y %s", index.versions().get(i - 1).version(),
						index.versions().get(i).version())
				.isPositive();
		}
		assertThat(index.current()).as("versión vigente").isEqualTo(index.versions().get(0).version());
	}

	@Test
	@DisplayName("FR-008: cada archivo publicado coincide con su hash y cada version tiene su documento de administracion")
	void shouldMatchTheRecordedHashes() throws IOException {
		VersionIndex index = PublishedVersions.read(API);
		List<String> problems = new ArrayList<>();
		for (PublishedVersion version : index.versions()) {
			Path folder = API.resolve(PublishedVersions.PUBLISHED).resolve(version.version());
			check(folder.resolve(PublishedVersions.OPENAPI_FILE), version.openapiSha256(), problems);
			check(folder.resolve(PublishedVersions.CHANGELOG_FILE), version.changelogSha256(), problems);
			check(folder.resolve(PublishedVersions.CHANGELOG_HTML_FILE), version.changelogHtmlSha256(), problems);
			Path admin = API.resolve(PublishedVersions.ADMIN).resolve(version.version())
				.resolve(PublishedVersions.OPENAPI_FILE);
			if (!Files.exists(admin)) {
				problems.add("Falta docs/api/admin/" + version.version() + "/openapi.json");
			}
			assertInfoVersion(folder.resolve(PublishedVersions.OPENAPI_FILE), version.version(), problems);
			assertInfoVersion(admin, version.version(), problems);
		}
		assertThat(problems).isEmpty();
	}

	@Test
	@DisplayName("FR-007: el identificador debe ser 1.MENOR.PARCHE sin sufijos")
	void shouldRejectInvalidIdentifiers() {
		for (String invalid : List.of("0.0.1-SNAPSHOT", "2.0.0", "1.0", "1.0.0-rc1", "1.0.0.0", "1.01.0", "v1.0.0", "")) {
			assertThatThrownBy(() -> PublishedVersions.validateIdentifier(invalid))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessage("Versión '" + invalid + "' inválida: se espera 1.MENOR.PARCHE");
		}
		PublishedVersions.validateIdentifier("1.0.0");
		PublishedVersions.validateIdentifier("1.12.3");
	}

	@Test
	@DisplayName("FR-007 / FR-008: no se publica una version repetida ni una que no sea mayor que la ultima")
	void shouldRejectRepeatedOrNotGreaterVersions() {
		VersionIndex index = VersionIndex.empty().with(version("1.0.0")).with(version("1.2.0"));
		assertThat(index.current()).isEqualTo("1.2.0");
		assertThat(index.versions()).extracting(PublishedVersion::version).containsExactly("1.2.0", "1.0.0");
		assertThatThrownBy(() -> index.with(version("1.2.0"))).hasMessage("La versión 1.2.0 ya está publicada");
		assertThatThrownBy(() -> index.with(version("1.1.9"))).hasMessage("1.1.9 debe ser mayor que 1.2.0");
		assertThat(index.with(version("1.10.0")).current()).as("comparación numérica, no de texto").isEqualTo("1.10.0");
	}

	@Test
	@DisplayName("data-model §5: el indice se escribe y se lee sin perdida")
	void shouldRoundTripTheIndex(@TempDir Path temp) throws IOException {
		VersionIndex index = VersionIndex.empty().with(version("1.0.0"));
		PublishedVersions.write(temp, index);
		assertThat(PublishedVersions.read(temp)).isEqualTo(index);
		assertThat(JsonMapper.builder().build()
			.readTree(Files.readString(temp.resolve("published").resolve("index.json"), StandardCharsets.UTF_8))
			.path("versions")
			.get(0)
			.has("changelogHtmlSha256")).isTrue();
	}

	private static PublishedVersion version(String version) {
		return new PublishedVersion(version, "2026-11-20", "a", "b", "c", false, 0);
	}

	private static void check(Path file, String expected, List<String> problems) throws IOException {
		if (!Files.exists(file)) {
			problems.add("Falta " + file);
		}
		else if (!PublishedVersions.sha256(file).equals(expected)) {
			problems.add(file + " no coincide con su hash en index.json");
		}
	}

	private static void assertInfoVersion(Path file, String version, List<String> problems) throws IOException {
		if (Files.exists(file)) {
			String actual = JsonMapper.builder().build().readTree(Files.readString(file, StandardCharsets.UTF_8))
				.path("info")
				.path("version")
				.asString();
			if (!version.equals(actual)) {
				problems.add(file + ": info.version '" + actual + "' no coincide con su carpeta " + version);
			}
		}
	}

}
