package com.mangateca.api.apidocs;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import com.mangateca.api.apidocs.ContractExamples.Example;

/**
 * Feature 026: reglas sobre el contrato publico, sin Spring ni base de datos. Lee {@code docs/api/openapi.json}, le
 * aplica {@link ContractProjection} y comprueba alcance (FR-013, FR-023), infraestructura (FR-024) y operationId
 * estables (R5). Las reglas de completitud, deprecacion y secretos se anaden en las fases siguientes.
 */
class PublicContractTests {

	/** Tipo de problema citado en una descripcion: {@code review-status-conflict}, {@code same-password}. */
	private static final Pattern PROBLEM_SLUG = Pattern.compile("\\b[a-z]+(?:-[a-z]+)+\\b");

	private static final Path CONTRACT = Path.of("docs", "api", "openapi.json");

	private static final List<String> HTTP_METHODS = List.of("get", "post", "put", "patch", "delete");

	/** Operaciones anonimas (15) y de cliente (37) del contrato publico. */
	private static final int PUBLIC_OPERATIONS = 52;

	private static final int ADMIN_OPERATIONS = 45;

	private static final Set<String> BARE_VERBS = Set.of("get", "list", "create", "update", "delete");

	private static final Pattern SUFFIXED_ID = Pattern.compile(".*_\\d+$");

	/** FR-024: ningun valor con forma de host interno, ruta de archivo o variable de entorno. */
	private static final Pattern INTERNAL_VALUE = Pattern.compile(
			"(?i)\\blocalhost\\b|127\\.0\\.0\\.1|\\b192\\.168\\.\\d+\\.\\d+|\\b10\\.\\d+\\.\\d+\\.\\d+"
					+ "|\\b172\\.(1[6-9]|2\\d|3[01])\\.\\d+\\.\\d+|\\.internal\\b|\\.local\\b|\\.svc\\.cluster"
					+ "|(^|[\\s\"'(])(/Users/|/home/|/var/|/etc/|/opt/|/tmp/)|\\b[A-Za-z]:\\\\"
					+ "|\\$\\{[^}]+}|\\bMANGATECA_[A-Z0-9_]+\\b");

	private static final Pattern PUBLISHED_VERSION = Pattern.compile("^1\\.(0|[1-9]\\d*)\\.(0|[1-9]\\d*)$");

	/** FR-028: patrones de secretos y datos personales que no pueden aparecer en un ejemplo ni en la guia. */
	private static final Pattern SIGNED_TOKEN = Pattern.compile("[A-Za-z0-9_-]{4,}\\.[A-Za-z0-9_-]{4,}\\.[A-Za-z0-9_-]{2,}");

	private static final Pattern PEM_BLOCK = Pattern.compile("-----BEGIN [A-Z ]+-----");

	private static final Pattern DIGIT_RUN = Pattern.compile("(?<![A-Za-z0-9-])(?:[0-9][ -]?){12,18}[0-9](?![A-Za-z0-9-])");

	private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@([A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,})");

	private static final Pattern KEY_PREFIX = Pattern
		.compile("AKIA[0-9A-Z]{16}|sk_live_[A-Za-z0-9]+|sk_test_[A-Za-z0-9]+|ghp_[A-Za-z0-9]+|github_pat_[A-Za-z0-9_]+|xox[abprs]-[A-Za-z0-9-]+");

	private static final Pattern SECRET_PROPERTY = Pattern.compile("(?i)^(apiKey|api_key|secret|clientSecret)$");

	private static final Set<String> ALLOWED_EMAIL_DOMAINS = Set.of("example.com", "example.org", "example.net");

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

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

	@Test
	@DisplayName("FR-014 / FR-015 / FR-016 / FR-020 / FR-027: cada operacion y area tiene descripcion, rol y ejemplos")
	void shouldDescribeAndExemplifyEveryOperation() {
		List<String> gaps = new ArrayList<>();
		Set<String> described = new TreeSet<>();
		for (JsonNode tag : publicContract.path("tags")) {
			if (tag.path("description").asString().isBlank()) {
				gaps.add("Área " + tag.path("name").asString() + ": sin descripción");
			}
			else {
				described.add(tag.path("name").asString());
			}
		}
		for (Map.Entry<String, JsonNode> path : publicContract.get("paths").properties()) {
			for (String method : HTTP_METHODS) {
				JsonNode operation = path.getValue().get(method);
				if (operation != null) {
					auditOperation(operation, gaps, described);
				}
			}
		}
		assertThat(gaps).as("Huecos de documentación (%d)", gaps.size()).isEmpty();
	}

	private static void auditOperation(JsonNode operation, List<String> gaps, Set<String> described) {
		String id = operation.path("operationId").asString();
		if (operation.path("description").asString().isBlank()) {
			gaps.add(id + ": sin descripción");
		}
		if (operation.path("summary").asString().isBlank()) {
			gaps.add(id + ": sin summary");
		}
		for (JsonNode tag : operation.path("tags")) {
			if (!described.contains(tag.asString())) {
				gaps.add(id + ": el área '" + tag.asString() + "' no existe o no tiene descripción");
			}
		}
		if (operation.has("requestBody") && !hasExamples(operation.path("requestBody").path("content"))) {
			gaps.add(id + ": sin ejemplo de petición");
		}
		for (Map.Entry<String, JsonNode> response : operation.path("responses").properties()) {
			String status = response.getKey();
			JsonNode content = response.getValue().path("content");
			if (status.startsWith("2") && content.size() > 0 && !hasExamples(content)) {
				gaps.add(id + ": sin ejemplo de éxito " + status);
			}
			if ((status.startsWith("4") || status.startsWith("5")) && !hasExamples(content)) {
				gaps.add(id + ": sin ejemplo de error " + status);
			}
			if (status.startsWith("4") || status.startsWith("5")) {
				// FR-016 / FR-027: cada error con nombre (`slug-en-kebab`) que la descripcion cita tiene su ejemplo.
				Matcher slugs = PROBLEM_SLUG.matcher(response.getValue().path("description").asString());
				while (slugs.find()) {
					if (!hasProblemExample(content, slugs.group())) {
						gaps.add(id + ": sin ejemplo del error " + slugs.group() + " en " + status);
					}
				}
			}
		}
		JsonNode security = operation.path("security");
		boolean anonymous = security.isArray() && security.isEmpty();
		if (!anonymous && !declaresRole(security)) {
			gaps.add(id + ": sin rol requerido");
		}
		if (isListing(operation)) {
			for (JsonNode parameter : operation.path("parameters")) {
				if ("query".equals(parameter.path("in").asString()) && parameter.path("examples").isEmpty()) {
					gaps.add(id + ": sin ejemplo de parámetro " + parameter.path("name").asString());
				}
			}
		}
	}

	/** Un listado pagina o se llama {@code list...}: sus parametros de filtro, orden y paginacion llevan ejemplo. */
	private static boolean isListing(JsonNode operation) {
		if (operation.path("operationId").asString().startsWith("list")) {
			return true;
		}
		for (JsonNode parameter : operation.path("parameters")) {
			String name = parameter.path("name").asString();
			if ("page".equals(name) || "size".equals(name)) {
				return true;
			}
		}
		return false;
	}

	private static boolean hasProblemExample(JsonNode content, String slug) {
		for (JsonNode media : content) {
			for (JsonNode example : media.path("examples")) {
				if (example.path("value").path("type").asString().endsWith(":" + slug)) {
					return true;
				}
			}
		}
		return false;
	}

	private static boolean hasExamples(JsonNode content) {
		for (JsonNode media : content) {
			if (!media.path("examples").isEmpty()) {
				return true;
			}
		}
		return false;
	}

	/** {@code bearerAuth} con al menos un rol conocido; heredar el requisito global sin rol no cuenta. */
	private static boolean declaresRole(JsonNode security) {
		for (JsonNode requirement : security) {
			for (JsonNode role : requirement.path("bearerAuth")) {
				if (Set.of("CUSTOMER", "ADMIN").contains(role.asString())) {
					return true;
				}
			}
		}
		return false;
	}

	@Test
	@DisplayName("FR-012 / US4-3: toda operacion deprecada indica desde que version y cual la reemplaza")
	void shouldDocumentDeprecations() {
		assertThat(deprecationProblems(publicContract)).as("deprecaciones incompletas").isEmpty();
	}

	@Test
	@DisplayName("FR-012: detecta una deprecacion sin x-deprecated-since, sin x-replaced-by, con alternativa inexistente o sin mencionarla")
	void shouldDetectIncompleteDeprecations() throws IOException {
		String contract = """
				{"paths":{
				 "/a":{"get":{"operationId":"listNew","description":"Nueva."}},
				 "/b":{"get":{"operationId":"incomplete","deprecated":true,"description":"Antigua. Usar listNew."}},
				 "/c":{"get":{"operationId":"noSince","deprecated":true,"x-replaced-by":"listNew","description":"Usar listNew."}},
				 "/d":{"get":{"operationId":"missingTarget","deprecated":true,"x-deprecated-since":"1.1.0","x-replaced-by":"nope","description":"Usar nope."}},
				 "/e":{"get":{"operationId":"silent","deprecated":true,"x-deprecated-since":"1.1.0","x-replaced-by":"listNew","description":"Antigua."}},
				 "/f":{"get":{"operationId":"complete","deprecated":true,"x-deprecated-since":"1.1.0","x-replaced-by":"listNew","description":"Antigua. Usar listNew."}}
				}}""";
		List<String> problems = deprecationProblems(MAPPER.readTree(contract));
		assertThat(problems).hasSize(4)
			.anyMatch(problem -> problem.startsWith("incomplete deprecada sin x-deprecated-since o x-replaced-by"))
			.anyMatch(problem -> problem.startsWith("noSince deprecada sin x-deprecated-since o x-replaced-by"))
			.anyMatch(problem -> problem.startsWith("missingTarget") && problem.contains("nope"))
			.anyMatch(problem -> problem.startsWith("silent") && problem.contains("no menciona"));
	}

	@Test
	@DisplayName("FR-018 / FR-028 / SC-007: ningun ejemplo ni la guia contiene secretos ni datos personales")
	void shouldNotContainSecretsInExamplesOrGuide() {
		List<String> findings = new ArrayList<>();
		for (Example example : ContractExamples.of(publicContract)) {
			scan("Ejemplo " + example.label(), example.value(), findings);
		}
		scanText("info.description", publicContract.path("info").path("description").asString(), findings);
		assertThat(findings).as("secretos o datos personales en la documentación").isEmpty();
	}

	@Test
	@DisplayName("FR-028: el detector reconoce cada patron y no confunde un ISBN ni los dominios reservados")
	void shouldDetectEachSecretPattern() throws IOException {
		String header = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"RS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
		String payload = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"sub\":\"x\"}".getBytes(StandardCharsets.UTF_8));
		String jwt = header + "." + payload + ".firma1234";
		String pem = "-----" + "BEGIN PRIVATE KEY-----";
		String card = luhnNumber("4", 16);
		String isbnLuhn = isbnThatPassesLuhn();

		assertThat(findings("{\"access_token\":\"" + jwt + "\"}")).singleElement().asString().contains("token firmado");
		assertThat(findings("{\"k\":\"" + pem + "\"}")).singleElement().asString().contains("bloque PEM");
		assertThat(findings("{\"n\":\"" + card + "\"}")).singleElement().asString().contains("tarjeta");
		assertThat(findings("{\"n\":\"" + card.substring(0, 4) + " " + card.substring(4, 8) + " " + card.substring(8, 12)
				+ " " + card.substring(12) + "\"}")).as("con espacios").hasSize(1);
		assertThat(findings("{\"isbn\":\"" + isbnLuhn + "\"}")).as("ISBN-13 válido que pasa Luhn").isEmpty();
		assertThat(findings("{\"e\":\"ana@gmail.com\"}")).singleElement().asString().contains("correo");
		assertThat(findings("{\"e\":\"cliente@mangateca.com\"}")).singleElement().asString().contains("correo");
		assertThat(findings("{\"e\":[\"a@mangateca.example\",\"b@example.com\",\"c@example.org\",\"d@example.net\",\"e@lector.example\",\"f@lector.test\"]}"))
			.as("dominios reservados").isEmpty();
		assertThat(findings("{\"k\":\"" + "AKIA" + "ABCDEFGHIJKLMNOP\"}")).singleElement().asString().contains("clave");
		assertThat(findings("{\"k\":\"" + "sk_live_" + "abc123\"}")).hasSize(1);
		assertThat(findings("{\"k\":\"" + "ghp_" + "abc123\"}")).hasSize(1);
		assertThat(findings("{\"apiKey\":\"valor-real\"}")).singleElement().asString().contains("apiKey");
		assertThat(findings("{\"clientSecret\":\"<secreto-de-ejemplo>\"}")).as("marcador <…>").isEmpty();
		assertThat(findings("{\"version\":\"1.0.0\",\"archivo\":\"openapi.json\",\"id\":\"5eed0000-0005-4000-8000-000000000003\"}"))
			.as("versiones, nombres de archivo y UUID no son tokens").isEmpty();
	}

	private static List<String> findings(String json) throws IOException {
		List<String> findings = new ArrayList<>();
		scan("Ejemplo prueba", MAPPER.readTree(json), findings);
		return findings;
	}

	private static List<String> deprecationProblems(JsonNode contract) {
		Set<String> operationIds = new TreeSet<>();
		for (Map.Entry<String, JsonNode> path : contract.get("paths").properties()) {
			for (String method : HTTP_METHODS) {
				JsonNode operation = path.getValue().get(method);
				if (operation != null) {
					operationIds.add(operation.path("operationId").asString());
				}
			}
		}
		List<String> problems = new ArrayList<>();
		for (Map.Entry<String, JsonNode> path : contract.get("paths").properties()) {
			for (String method : HTTP_METHODS) {
				JsonNode operation = path.getValue().get(method);
				if (operation == null || !operation.path("deprecated").asBoolean(false)) {
					continue;
				}
				String id = operation.path("operationId").asString();
				String since = operation.path("x-deprecated-since").asString("");
				String replacedBy = operation.path("x-replaced-by").asString("");
				if (!PUBLISHED_VERSION.matcher(since).matches() || replacedBy.isEmpty()) {
					problems.add(id + " deprecada sin x-deprecated-since o x-replaced-by");
				}
				else if (!operationIds.contains(replacedBy)) {
					problems.add(id + " deprecada: x-replaced-by '" + replacedBy + "' no es un operationId del contrato");
				}
				else if (!operation.path("description").asString().contains(replacedBy)) {
					problems.add(id + " deprecada: la descripción no menciona la alternativa " + replacedBy);
				}
			}
		}
		return problems;
	}

	/** Busca secretos en los textos y en los nombres de propiedad de un valor de ejemplo. */
	private static void scan(String location, JsonNode node, List<String> findings) {
		if (node.isString()) {
			scanText(location, node.asString(), findings);
		}
		else if (node.isObject()) {
			for (Map.Entry<String, JsonNode> property : node.properties()) {
				if (SECRET_PROPERTY.matcher(property.getKey()).matches() && property.getValue().isString()
						&& !property.getValue().asString().matches("^<.*>$")) {
					findings.add(location + " contiene clave o secreto: propiedad " + property.getKey() + " = "
							+ mask(property.getValue().asString()));
				}
				scan(location, property.getValue(), findings);
			}
		}
		else if (node.isArray()) {
			node.forEach(child -> scan(location, child, findings));
		}
	}

	private static void scanText(String location, String text, List<String> findings) {
		Matcher token = SIGNED_TOKEN.matcher(text);
		while (token.find()) {
			if (isJose(token.group().substring(0, token.group().indexOf('.')))) {
				findings.add(location + " contiene token firmado: " + mask(token.group()));
			}
		}
		Matcher pem = PEM_BLOCK.matcher(text);
		while (pem.find()) {
			findings.add(location + " contiene bloque PEM: " + mask(pem.group()));
		}
		Matcher digits = DIGIT_RUN.matcher(text);
		while (digits.find()) {
			String number = digits.group().replaceAll("[ -]", "");
			if (number.length() >= 13 && number.length() <= 19 && luhn(number) && !isIsbn13(number)) {
				findings.add(location + " contiene número de tarjeta: " + mask(number));
			}
		}
		Matcher email = EMAIL.matcher(text);
		while (email.find()) {
			String domain = email.group(1).toLowerCase(Locale.ROOT);
			if (!ALLOWED_EMAIL_DOMAINS.contains(domain) && !domain.endsWith(".example") && !domain.endsWith(".test")) {
				findings.add(location + " contiene correo fuera de los dominios reservados: " + mask(email.group()));
			}
		}
		Matcher key = KEY_PREFIX.matcher(text);
		while (key.find()) {
			findings.add(location + " contiene clave o secreto: " + mask(key.group()));
		}
	}

	/** El primer segmento de un token firmado es una cabecera JOSE: JSON en base64url con {@code alg}. */
	private static boolean isJose(String segment) {
		try {
			JsonNode header = MAPPER.readTree(new String(Base64.getUrlDecoder().decode(segment), StandardCharsets.UTF_8));
			return header.isObject() && header.has("alg");
		}
		catch (RuntimeException ex) {
			return false;
		}
	}

	private static boolean luhn(String number) {
		int sum = 0;
		boolean doubled = false;
		for (int i = number.length() - 1; i >= 0; i--) {
			int digit = number.charAt(i) - '0';
			if (doubled) {
				digit *= 2;
				if (digit > 9) {
					digit -= 9;
				}
			}
			sum += digit;
			doubled = !doubled;
		}
		return sum % 10 == 0;
	}

	/** ISBN-13 valido: prefijo 978/979 y digito de control correcto. */
	private static boolean isIsbn13(String number) {
		if (number.length() != 13 || !(number.startsWith("978") || number.startsWith("979"))) {
			return false;
		}
		int sum = 0;
		for (int i = 0; i < 12; i++) {
			sum += (number.charAt(i) - '0') * (i % 2 == 0 ? 1 : 3);
		}
		return (10 - sum % 10) % 10 == number.charAt(12) - '0';
	}

	private static String mask(String value) {
		return value.length() <= 6 ? "***" : value.substring(0, 3) + "***" + value.substring(value.length() - 2);
	}

	/** Un numero de {@code length} digitos con el prefijo dado que pasa Luhn. */
	private static String luhnNumber(String prefix, int length) {
		StringBuilder body = new StringBuilder(prefix);
		while (body.length() < length - 1) {
			body.append('1');
		}
		for (int check = 0; check < 10; check++) {
			String candidate = body.toString() + check;
			if (luhn(candidate)) {
				return candidate;
			}
		}
		throw new IllegalStateException("sin dígito de control Luhn");
	}

	/** Un ISBN-13 valido (prefijo 978) cuya cadena de digitos tambien pasa Luhn: el caso que no debe tomarse por tarjeta. */
	private static String isbnThatPassesLuhn() {
		for (int middle = 0; middle < 1_000_000; middle++) {
			String body = "978" + String.format("%06d", middle) + "000";
			int sum = 0;
			for (int i = 0; i < 12; i++) {
				sum += (body.charAt(i) - '0') * (i % 2 == 0 ? 1 : 3);
			}
			String isbn = body + ((10 - sum % 10) % 10);
			if (luhn(isbn)) {
				return isbn;
			}
		}
		throw new IllegalStateException("sin ISBN que pase Luhn");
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
