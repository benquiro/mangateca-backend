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

    private static final Pattern PINNED_SHA = Pattern.compile("^[a-zA-Z0-9_.-]+/[a-zA-Z0-9_.-]+@[0-9a-f]{40}$");

    private static final String CHECKOUT_ACTION =
            "actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1";

    private static final String SETUP_JAVA_ACTION =
            "actions/setup-java@77dd5b2ce225ea11469928ac317850245a74ae78";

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

    @SuppressWarnings("unchecked")
    private static Map<String, Object> loadWorkflow() throws IOException {
        String yaml = Files.readString(WORKFLOW, StandardCharsets.UTF_8);
        return new Yaml().load(yaml);
    }

    @SuppressWarnings("unchecked")
    private static Map<Object, Object> asMap(Object value) {
        assertThat(value).isInstanceOf(Map.class);
        return (Map<Object, Object>) value;
    }
}
