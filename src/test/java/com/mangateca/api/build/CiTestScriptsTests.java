package com.mangateca.api.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Scripts de CI que deciden que tests corre cada pipeline (testing basado en riesgo). */
class CiTestScriptsTests {

	private static final Path TIER_SCRIPT = Path.of("scripts", "ci-test-tier.sh").toAbsolutePath();

	private static final String MODULE_CLASS = "src/main/java/com/mangateca/api/catalog/Product.java";

	@TempDir
	Path repo;

	@ParameterizedTest(name = "{0} {1} -> seleccion por cambios: {2}")
	@CsvSource({
			"M, src/main/java/com/mangateca/api/catalog/Product.java, true",
			"A, src/test/java/com/mangateca/api/order/OrderIT.java, true",
			"A, specs/021-x/spec.md, true",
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
	@DisplayName("Fuera de un PR corre todo, incluidos los tests de rendimiento")
	void runsEverythingOutsidePullRequests() throws Exception {
		assertThat(run(this.repo, "bash", TIER_SCRIPT.toString(), "push")).isEqualTo("-Dtest.excludedGroups=none");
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
