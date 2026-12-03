package com.mangateca.api.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/**
 * FR-001..FR-004 (contracts/operations.md §1): valida la estructura, seguridad, concurrencia y comando
 * de verificacion del flujo de integracion continua.
 */
class CiWorkflowTests {

    private static final Path WORKFLOW = Path.of(".github", "workflows", "ci.yml");

    private static final Path DEPENDENCY_SCAN_WORKFLOW = Path.of(".github", "workflows", "dependency-scan.yml");

    private static final Path NIGHTLY_WORKFLOW = Path.of(".github", "workflows", "nightly.yml");

    private static final Pattern PINNED_SHA = Pattern.compile("^[a-zA-Z0-9_.-]+/[a-zA-Z0-9_.-]+@[0-9a-f]{40}$");

    private static final String CHECKOUT_ACTION =
            "actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1";

    private static final String SETUP_JAVA_ACTION =
            "actions/setup-java@77dd5b2ce225ea11469928ac317850245a74ae78";

    private static final String TRIVY_ACTION =
            "aquasecurity/trivy-action@ed142fd0673e97e23eac54620cfb913e5ce36c25";

    @Test
    @DisplayName("FR-001..FR-004: .github/workflows/ci.yml cumple disparadores, permisos, concurrencia, SHAs y verify")
    void validatesCiWorkflowContract() throws IOException {
        assertThat(WORKFLOW).exists();

        Map<String, Object> root = loadWorkflow();
        assertThat(root).containsEntry("name", "ci");

        Map<Object, Object> triggers = asMap(root.containsKey("on") ? root.get("on") : root.get(Boolean.TRUE));
        assertThat(asMap(triggers.get("pull_request")).get("branches")).isEqualTo(List.of("main"));
        assertThat(asMap(triggers.get("push")).get("branches")).isEqualTo(List.of("main"));
        assertThat(triggers.containsKey("workflow_dispatch")).isTrue();

        Map<Object, Object> permissions = asMap(root.get("permissions"));
        assertThat(permissions).containsExactlyEntriesOf(Map.of("contents", "read"));

        Map<Object, Object> concurrency = asMap(root.get("concurrency"));
        assertThat(concurrency)
                .containsEntry("group", "ci-${{ github.workflow }}-${{ github.event.pull_request.number || github.ref }}")
                .containsEntry("cancel-in-progress", "${{ github.event_name == 'pull_request' }}");

        Map<Object, Object> jobs = asMap(root.get("jobs"));
        Map<Object, Object> verify = asMap(jobs.get("verify"));
        assertThat(verify)
                .containsEntry("runs-on", "ubuntu-latest")
                .containsEntry("timeout-minutes", 25);

        @SuppressWarnings("unchecked")
        List<Map<?, ?>> steps = (List<Map<?, ?>>) verify.get("steps");
        assertThat(steps).isNotEmpty();

        List<String> usesSteps = steps.stream()
                .filter(step -> step.containsKey("uses"))
                .map(step -> String.valueOf(step.get("uses")))
                .toList();
        assertThat(usesSteps).isNotEmpty().allSatisfy(uses -> assertThat(uses).matches(PINNED_SHA));
        assertThat(usesSteps).containsExactly(CHECKOUT_ACTION, SETUP_JAVA_ACTION);

        Map<?, ?> setupJavaStep = steps.stream()
                .filter(step -> SETUP_JAVA_ACTION.equals(step.get("uses")))
                .findFirst()
                .orElseThrow();
        assertThat(asMap(setupJavaStep.get("with")))
                .containsEntry("distribution", "temurin")
                .containsEntry("java-version", "25")
                .containsEntry("cache", "maven");

        List<String> runCommands = steps.stream()
                .filter(step -> step.containsKey("run"))
                .map(step -> String.valueOf(step.get("run")))
                .toList();
        assertThat(runCommands)
                .anyMatch(cmd -> cmd.contains("./mvnw -B verify"))
                .noneMatch(cmd -> cmd.contains("-DskipTests") || cmd.contains("-Dmaven.test.skip"));
    }

    @Test
    @DisplayName("H21: ci.yml y dependency-scan.yml fijan acciones por SHA, escanean imagen con Trivy, lint deploy y smoke Compose TLS")
    void validatesImageTrivyLintAndComposeSmokeGates() throws IOException {
        Map<String, Object> ci = loadYaml(WORKFLOW);
        Map<Object, Object> ciJobs = asMap(ci.get("jobs"));

        assertAllActionsShaPinned(ciJobs);

        Map<Object, Object> imageJob = asMap(ciJobs.get("image"));
        List<Map<?, ?>> imageSteps = asSteps(imageJob);
        assertThat(imageSteps)
                .filteredOn(step -> step.containsKey("uses"))
                .map(step -> String.valueOf(step.get("uses")))
                .contains(CHECKOUT_ACTION, TRIVY_ACTION);
        String imageRunJoined = joinedRuns(imageSteps);
        assertThat(imageRunJoined)
                .contains("application-dev")
                .contains("db/seed")
                .contains("compose.multi-instance.yaml config -q")
                .contains("nginx:1\\.27");

        assertThat(ciJobs).containsKey("compose-smoke");
        Map<Object, Object> smokeJob = asMap(ciJobs.get("compose-smoke"));
        String smokeRunJoined = joinedRuns(asSteps(smokeJob));
        assertThat(smokeRunJoined)
                .contains("compose.multi-instance.yaml")
                .contains("/actuator/health")
                .contains("https://")
                .contains("ps");

        Map<String, Object> depScan = loadYaml(DEPENDENCY_SCAN_WORKFLOW);
        Map<Object, Object> depJobs = asMap(depScan.get("jobs"));
        assertAllActionsShaPinned(depJobs);
        assertThat(depJobs).containsKey("image-scan");
        List<Map<?, ?>> imageScanSteps = asSteps(asMap(depJobs.get("image-scan")));
        assertThat(imageScanSteps)
                .filteredOn(step -> step.containsKey("uses"))
                .map(step -> String.valueOf(step.get("uses")))
                .contains(TRIVY_ACTION);
    }

    @Test
    @DisplayName("RBT: ci.yml reparte shards por tiempo y elige el nivel de tests segun el evento")
    void validatesRiskBasedTiers() throws IOException {
        List<Map<?, ?>> steps = asSteps(asMap(asMap(loadWorkflow().get("jobs")).get("verify")));

        // La seleccion por cambios compara contra el commit base del PR: hace falta el historial.
        assertThat(asMap(steps.getFirst().get("with"))).containsEntry("fetch-depth", 0);
        assertThat(joinedRuns(steps))
                .contains("scripts/ci-test-shard.sh \"${{ matrix.shard }}\" 4")
                .contains("scripts/ci-test-tier.sh \"${{ github.event_name }}\" \"$BASE_SHA\"");
    }

    @Test
    @DisplayName("RBT: nightly.yml corre la suite completa, con rendimiento y cobertura")
    void validatesNightlyWorkflowRunsEverything() throws IOException {
        Map<String, Object> nightly = loadYaml(NIGHTLY_WORKFLOW);
        Map<Object, Object> triggers = asMap(nightly.containsKey("on") ? nightly.get("on") : nightly.get(Boolean.TRUE));
        assertThat(triggers.containsKey("schedule")).isTrue();
        assertThat(triggers.containsKey("workflow_dispatch")).isTrue();
        assertThat(asMap(nightly.get("permissions"))).containsExactlyEntriesOf(Map.of("contents", "read"));

        Map<Object, Object> jobs = asMap(nightly.get("jobs"));
        assertAllActionsShaPinned(jobs);
        assertThat(joinedRuns(asSteps(asMap(jobs.get("full")))))
                .contains("./mvnw -B verify -Pcoverage -Dtest.excludedGroups=none")
                .doesNotContain("-DskipTests", "-Dmaven.test.skip", "-Dtest.skipOptimizations=false");
    }

    private static void assertAllActionsShaPinned(Map<Object, Object> jobs) {
        for (Object jobValue : jobs.values()) {
            for (Map<?, ?> step : asSteps(asMap(jobValue))) {
                if (step.containsKey("uses")) {
                    assertThat(String.valueOf(step.get("uses"))).matches(PINNED_SHA);
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<?, ?>> asSteps(Map<Object, Object> job) {
        assertThat(job.get("steps")).isInstanceOf(List.class);
        return (List<Map<?, ?>>) job.get("steps");
    }

    private static String joinedRuns(List<Map<?, ?>> steps) {
        return steps.stream()
                .filter(step -> step.containsKey("run"))
                .map(step -> String.valueOf(step.get("run")))
                .reduce("", (a, b) -> a + "\n" + b);
    }

    private static Map<String, Object> loadWorkflow() throws IOException {
        return loadYaml(WORKFLOW);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> loadYaml(Path path) throws IOException {
        String yaml = Files.readString(path, StandardCharsets.UTF_8);
        return new Yaml().load(yaml);
    }

    @SuppressWarnings("unchecked")
    private static Map<Object, Object> asMap(Object value) {
        assertThat(value).isInstanceOf(Map.class);
        return (Map<Object, Object>) value;
    }
}
