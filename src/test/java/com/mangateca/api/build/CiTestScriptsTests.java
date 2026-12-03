package com.mangateca.api.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Scripts de CI que deciden que tests corre cada pipeline (testing basado en riesgo). */
class CiTestScriptsTests {

	private static final Path TIER_SCRIPT = Path.of("scripts", "ci-test-tier.sh").toAbsolutePath();

	private static final Path SHARD_SCRIPT = Path.of("scripts", "ci-test-shard.sh");

	private static final String MODULE_CLASS = "src/main/java/com/mangateca/api/catalog/Product.java";

	@TempDir
	Path repo;

	@ParameterizedTest(name = "{0} {1} -> seleccion por cambios: {2}")
	@CsvSource({
			"M, src/main/java/com/mangateca/api/catalog/Product.java, true",
			"A, src/test/java/com/mangateca/api/order/OrderIT.java, true",
			"A, docs/api/acknowledgements/9.9.0.md, true",
			"M, src/test/java/com/mangateca/api/catalog/CatalogTestData.java, false",
			"M, src/main/java/com/mangateca/api/ApiApplication.java, false",
			"M, src/main/java/com/mangateca/api/catalog/package-info.java, false",
			"D, src/main/java/com/mangateca/api/catalog/Product.java, false",
			"A, src/main/resources/db/migration/V99__x.sql, false",
			"M, pom.xml, false",
			"M, .github/workflows/ci.yml, false",
			"M, docs/api/openapi.json, false" })
	@DisplayName("En un PR solo se seleccionan tests si todos los cambios los entiende Spring Modulith")
	void selectsByChangesOnlyForSafeDiffs(String status, String file, boolean selective) throws Exception {
		git("init", "-q");
		write(MODULE_CLASS, "base");
		write(file, "base");
		String base = commit();
		if (status.equals("D")) {
			Files.delete(this.repo.resolve(file));
		}
		else {
			write(file, "changed");
		}
		commit();

		String arguments = run(this.repo, "bash", TIER_SCRIPT.toString(), "pull_request", base);

		assertThat(arguments).isEqualTo(selective
				? "-Dtest.skipOptimizations=false -Dspring.modulith.test.reference-commit=" + base
				: "");
	}

	@Test
	@DisplayName("Un test modificado con @Nested no activa la seleccion: sus clases anidadas se omitirian")
	void runsEverythingWhenAChangedTestHasNestedClasses() throws Exception {
		String test = "src/test/java/com/mangateca/api/order/OrderTests.java";
		git("init", "-q");
		write(test, "base");
		String base = commit();
		write(test, "class OrderTests { @Nested class Place {} }");
		commit();

		assertThat(run(this.repo, "bash", TIER_SCRIPT.toString(), "pull_request", base)).isEmpty();
	}

	@Test
	@DisplayName("Fuera de un PR corre todo, incluidos los tests de rendimiento")
	void runsEverythingOutsidePullRequests() throws Exception {
		assertThat(run(this.repo, "bash", TIER_SCRIPT.toString(), "push")).isEqualTo("-Dtest.excludedGroups=none");
	}

	@Test
	@DisplayName("Los 4 shards reparten cada clase de test exactamente una vez")
	void shardsRunEveryTestClassExactlyOnce() throws Exception {
		List<String> sharded = new ArrayList<>();
		for (int shard = 0; shard < 4; shard++) {
			String classes = run(Path.of("."), "bash", SHARD_SCRIPT.toString(), String.valueOf(shard), "4");
			assertThat(classes).as("shard %d", shard).isNotEmpty();
			sharded.addAll(List.of(classes.split(",")));
		}

		Path sources = Path.of("src", "test", "java");
		try (Stream<Path> files = Files.walk(sources)) {
			assertThat(sharded).containsExactlyInAnyOrderElementsOf(files
					.filter(file -> file.toString().endsWith("Tests.java") || file.toString().endsWith("IT.java"))
					.map(file -> sources.relativize(file).toString().replace(".java", "").replace('/', '.'))
					.toList());
		}
	}

	private void write(String file, String content) throws IOException {
		Path path = this.repo.resolve(file);
		Files.createDirectories(path.getParent());
		Files.writeString(path, content);
	}

	private String commit() throws Exception {
		git("add", "-A");
		git("-c", "user.name=ci", "-c", "user.email=ci@example.test", "-c", "commit.gpgsign=false", "commit", "-q",
				"-m", "x");
		return git("rev-parse", "HEAD");
	}

	private String git(String... arguments) throws Exception {
		List<String> command = new ArrayList<>(List.of("git"));
		command.addAll(List.of(arguments));
		return run(this.repo, command.toArray(String[]::new));
	}

	private static String run(Path directory, String... command) throws Exception {
		Process process = new ProcessBuilder(command).directory(directory.toFile()).redirectErrorStream(true).start();
		String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
		assertThat(process.waitFor()).as(output).isZero();
		return output;
	}

}
