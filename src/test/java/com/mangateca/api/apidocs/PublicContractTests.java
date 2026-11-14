package com.mangateca.api.apidocs;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Feature 026: reglas sobre el contrato publico, sin Spring ni base de datos. Lee {@code docs/api/openapi.json}, le
 * aplica {@link ContractProjection} y comprueba alcance (FR-013, FR-023), infraestructura (FR-024) y operationId
 * estables (R5). Las reglas de completitud, deprecacion y secretos se anaden en las fases siguientes.
 */
class PublicContractTests {

	private static final Path CONTRACT = Path.of("docs", "api", "openapi.json");

	private static final List<String> HTTP_METHODS = List.of("get", "post", "put", "patch", "delete");

	/** Operaciones anonimas (14) y de cliente (33) del contrato publico. */
	private static final int PUBLIC_OPERATIONS = 47;

	private static final int ADMIN_OPERATIONS = 44;

	private static final Set<String> BARE_VERBS = Set.of("get", "list", "create", "update", "delete");

	private static final Pattern SUFFIXED_ID = Pattern.compile(".*_\\d+$");

	/** FR-024: ningun valor con forma de host interno, ruta de archivo o variable de entorno. */
	private static final Pattern INTERNAL_VALUE = Pattern.compile(
			"(?i)\\blocalhost\\b|127\\.0\\.0\\.1|\\b192\\.168\\.\\d+\\.\\d+|\\b10\\.\\d+\\.\\d+\\.\\d+"
					+ "|\\b172\\.(1[6-9]|2\\d|3[01])\\.\\d+\\.\\d+|\\.internal\\b|\\.local\\b|\\.svc\\.cluster"
					+ "|(^|[\\s\"'(])(/Users/|/home/|/var/|/etc/|/opt/|/tmp/)|\\b[A-Za-z]:\\\\"
					+ "|\\$\\{[^}]+}|\\bMANGATECA_[A-Z0-9_]+\\b");

	private static JsonNode full;

	private static JsonNode publicContract;

	private static JsonNode adminContract;

	@BeforeAll
	static void loadContract() throws IOException {
		full = JsonMapper.builder().build().readTree(Files.readString(CONTRACT, StandardCharsets.UTF_8));
		publicContract = ContractProjection.publicContract(full, "1.0.0");
		adminContract = ContractProjection.adminContract(full, "1.0.0");
	}

	@Test
	@DisplayName("FR-013: el contrato publico tiene exactamente las operaciones anonimas y de cliente")
	void shouldHaveExactlyTheAnonymousAndCustomerOperations() {
		assertThat(operationNames(publicContract)).as("operaciones del contrato publico").hasSize(PUBLIC_OPERATIONS);
		assertThat(operationNames(full)).as("operaciones del contrato completo")
			.hasSize(PUBLIC_OPERATIONS + ADMIN_OPERATIONS);
	}

	@Test
	@DisplayName("FR-013 / FR-023: el contrato publico no contiene administracion, sondas, actuator ni metricas")
	void shouldNotContainAdministrationOrInternalRoutes() {
		List<String> leaks = new ArrayList<>();
		for (String operation : operationNames(publicContract)) {
			String path = operation.substring(operation.indexOf(' ') + 1);
			if (path.startsWith("/api/v1/admin/") || !path.startsWith("/api/v1/") || path.contains("/probes")
					|| path.contains("actuator") || path.contains("metrics") || path.contains("prometheus")) {
				leaks.add("Contrato público contiene " + operation);
			}
		}
		assertThat(leaks).isEmpty();
	}

	@Test
	@DisplayName("FR-013: ningun esquema alcanzable solo desde administracion aparece en el contrato publico")
	void shouldNotExposeAdministrationOnlySchemas() {
		assertThat(schemaNames(publicContract)).as("esquemas públicos").doesNotContain("AdminUserResponse");
		Set<String> adminOnly = new TreeSet<>(schemaNames(adminContract));
		adminOnly.removeAll(sharedReferences());
		assertThat(adminOnly).as("esquemas solo de administración").isNotEmpty();
		assertThat(schemaNames(publicContract)).as("esquemas solo de administración presentes en el contrato público")
			.doesNotContainAnyElementsOf(adminOnly);
	}

	@Test
	@DisplayName("FR-013: el documento de administracion tiene solo operaciones /api/v1/admin/**")
	void shouldProjectTheAdministrationDocument() {
		List<String> operations = operationNames(adminContract);
		assertThat(operations).as("operaciones de administración").hasSize(ADMIN_OPERATIONS);
		assertThat(operations).allSatisfy(
				operation -> assertThat(operation.substring(operation.indexOf(' ') + 1)).startsWith("/api/v1/admin/"));
		assertThat(adminContract.path("info").path("version").asString()).isEqualTo("1.0.0");
	}

	@Test
	@DisplayName("FR-024: sin servers ni valores con forma de host interno, ruta de archivo o variable de entorno")
	void shouldNotLeakInfrastructure() {
		assertThat(publicContract.has("servers")).as("servers").isFalse();
		List<String> leaks = new ArrayList<>();
		scanStrings(publicContract, "", leaks);
		assertThat(leaks).as("valores de infraestructura en el contrato público").isEmpty();
	}

	@Test
	@DisplayName("R5: ningun operationId publico termina en _N ni es un verbo suelto")
	void shouldHaveStableOperationIds() {
		List<String> invalid = new ArrayList<>();
		for (Map.Entry<String, JsonNode> path : publicContract.get("paths").properties()) {
			for (String method : HTTP_METHODS) {
				JsonNode operation = path.getValue().get(method);
				if (operation == null) {
					continue;
				}
				String operationId = operation.path("operationId").asString();
				if (operationId.isEmpty() || SUFFIXED_ID.matcher(operationId).matches()
						|| BARE_VERBS.contains(operationId)) {
					invalid.add(method.toUpperCase(Locale.ROOT) + " " + path.getKey() + " -> '" + operationId + "'");
				}
			}
		}
		assertThat(invalid).as("operationId inestables").isEmpty();
	}

	/** Nombres {@code MÉTODO ruta} de las operaciones de un contrato, ordenados. */
	private static List<String> operationNames(JsonNode contract) {
		List<String> names = new ArrayList<>();
		for (Map.Entry<String, JsonNode> path : contract.get("paths").properties()) {
			for (String method : HTTP_METHODS) {
				if (path.getValue().has(method)) {
					names.add(method.toUpperCase(Locale.ROOT) + " " + path.getKey());
				}
			}
		}
		return names.stream().sorted().toList();
	}

	private static Set<String> schemaNames(JsonNode contract) {
		Set<String> names = new TreeSet<>();
		contract.path("components").path("schemas").propertyNames().forEach(names::add);
		return names;
	}

	/** Esquemas de administracion que tambien alcanza el contrato publico (compartidos). */
	private static Set<String> sharedReferences() {
		Set<String> shared = new TreeSet<>(schemaNames(adminContract));
		shared.retainAll(schemaNames(publicContract));
		return shared;
	}

	private static void scanStrings(JsonNode node, String pointer, List<String> leaks) {
		if (node.isString()) {
			if (INTERNAL_VALUE.matcher(node.asString()).find()) {
				leaks.add(pointer + ": " + node.asString());
			}
		}
		else if (node.isObject()) {
			for (Map.Entry<String, JsonNode> property : node.properties()) {
				scanStrings(property.getValue(), pointer + "/" + property.getKey(), leaks);
			}
		}
		else if (node.isArray()) {
			for (int i = 0; i < node.size(); i++) {
				scanStrings(node.get(i), pointer + "/" + i, leaks);
			}
		}
	}

}
