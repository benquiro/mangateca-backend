package com.mangateca.api.apidocs;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.util.UriBuilder;

import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.apidocs.ContractExamples.Example;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Feature 026 (FR-018, FR-019, FR-020, FR-029, US2-4, US5-5): los ejemplos del contrato publico estan respaldados por la
 * semilla. Todo UUID {@code 5eed0000-...} citado existe; los ejemplos de registro usan correos reservados que no
 * existen; todo otro UUID usa el prefijo {@code ea000000-} y no existe; cada listado con parametros de ejemplo devuelve
 * elementos; y cada ejemplo de exito de un {@code GET} anonimo se reproduce contra la API.
 *
 * <p>
 * Contexto y base propios (R7): la propiedad {@code mangateca.apidocs.examples-it} lo distingue de {@code SeedDataIT}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = { "mangateca.seed.enabled=true", "mangateca.apidocs.examples-it=true" })
@AutoConfigureRestTestClient
@Import(TestcontainersConfiguration.class)
class ApiExamplesSeedIT {

	private static final Path CONTRACT = Path.of("docs", "api", "openapi.json");

	private static final String PASSWORD = "Mangateca2026!";

	/** Cuentas de la semilla con las que se prueban los listados autenticados, en orden de preferencia. */
	private static final List<String> CUSTOMERS = List.of("cliente@mangateca.example", "lectora@example.com",
			"cliente01@example.com", "cliente02@example.com", "otaku@example.com", "comiquero@example.com");

	private static final Pattern UUID = Pattern
		.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

	private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");

	/** Codigo de entidad de la semilla ({@code 5eed0000-EEEE-...}) -> tabla (docs/seed-data.md, "Patron de IDs"). */
	private static final Map<String, String> TABLES = Map.ofEntries(Map.entry("0001", "publishers"),
			Map.entry("0002", "authors"), Map.entry("0003", "genres"), Map.entry("0004", "series"),
			Map.entry("0005", "products"), Map.entry("0006", "users"), Map.entry("0007", "shipping_addresses"),
			Map.entry("0008", "orders"), Map.entry("0009", "order_lines"), Map.entry("000a", "order_status_changes"),
			Map.entry("000b", "payment_attempts"), Map.entry("000c", "refunds"), Map.entry("000d", "stock_movements"),
			Map.entry("000e", "carts"), Map.entry("000f", "cart_items"), Map.entry("0010", "admin_audit_entries"),
			Map.entry("0011", "reviews"), Map.entry("0012", "restock_alerts"),
			Map.entry("0013", "payment_idempotency_keys"), Map.entry("0014", "payment_notifications"),
			Map.entry("0016", "collections"), Map.entry("0017", "newsletter_subscriptions"),
			Map.entry("0018", "contact_messages"), Map.entry("0019", "return_requests"));

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static JsonNode contract;

	private static List<Example> examples;

	private static Map<String, Operation> operations;

	@Autowired
	private RestTestClient client;

	@Autowired
	private JdbcTemplate jdbc;

	/** Una operacion del contrato con su metodo y ruta. */
	private record Operation(String method, String path, JsonNode node) {

		boolean anonymous() {
			return this.node.path("security").isArray() && this.node.path("security").isEmpty();
		}

	}

	@BeforeAll
	static void loadContract() throws IOException {
		JsonNode full = MAPPER.readTree(Files.readString(CONTRACT, StandardCharsets.UTF_8));
		contract = ContractProjection.publicContract(full, "1.0.0");
		examples = ContractExamples.of(contract);
		operations = new LinkedHashMap<>();
		for (Map.Entry<String, JsonNode> path : contract.get("paths").properties()) {
			for (Map.Entry<String, JsonNode> operation : path.getValue().properties()) {
				if (operation.getValue().has("operationId")) {
					operations.put(operation.getValue().get("operationId").asString(),
							new Operation(operation.getKey(), path.getKey(), operation.getValue()));
				}
			}
		}
	}

	@Test
	@DisplayName("FR-018 / FR-029: todo UUID y correo citado en un ejemplo existe en la semilla o esta reservado")
	void shouldBackEveryReferencedIdAndEmailWithTheSeed() {
		List<String> problems = new ArrayList<>();
		// Correos que un ejemplo de register da de alta: login y me de los recorridos los reutilizan.
		Set<String> registered = new LinkedHashSet<>();
		for (Example example : examples) {
			if ("register".equals(example.operationId())) {
				Set<String> strings = new LinkedHashSet<>();
				collectStrings(example.value(), strings);
				strings.forEach(text -> {
					Matcher found = EMAIL.matcher(text);
					while (found.find()) {
						registered.add(found.group().toLowerCase(Locale.ROOT));
					}
				});
			}
		}
		for (Example example : examples) {
			Set<String> strings = new LinkedHashSet<>();
			collectStrings(example.value(), strings);
			boolean registration = "register".equals(example.operationId());
			for (String text : strings) {
				checkUuids(example, text, problems);
				checkEmails(example, text, registration, registered, problems);
			}
		}
		assertThat(problems).as("Ejemplos con datos que la semilla no respalda (%d)", problems.size()).isEmpty();
	}

	@Test
	@DisplayName("FR-020 / FR-029: cada listado con parametros de ejemplo devuelve al menos un elemento sobre la semilla")
	void shouldReturnResultsForEveryListingExample() {
		List<String> problems = new ArrayList<>();
		Map<String, String> tokens = new LinkedHashMap<>();
		for (Example example : examples) {
			Operation operation = operations.get(example.operationId());
			if (!example.location().startsWith("parameter:") || !isQueryParameter(operation, example)) {
				continue;
			}
			String parameter = example.location().substring("parameter:".length());
			boolean found = false;
			for (String account : operation.anonymous() ? List.of("") : CUSTOMERS) {
				String token = account.isEmpty() ? null : tokens.computeIfAbsent(account, this::login);
				EntityExchangeResult<String> result = get(operation, Map.of(parameter, example.value()), example.name(),
						token);
				if (result.getStatus().is2xxSuccessful() && elements(parse(result.getResponseBody())) > 0) {
					found = true;
					break;
				}
			}
			if (!found) {
				problems.add("Ejemplo de parámetros " + example.operationId() + "/" + example.name() + " ("
						+ parameter + ") no devuelve resultados sobre la semilla");
			}
		}
		assertThat(problems).as("Listados sin resultados (%d)", problems.size()).isEmpty();
	}

	@Test
	@DisplayName("FR-029 / US5-5: cada ejemplo de exito de un GET anonimo se reproduce y coincide con la API")
	void shouldReproduceEveryAnonymousGetExample() {
		List<String> problems = new ArrayList<>();
		for (Example example : examples) {
			Operation operation = operations.get(example.operationId());
			if (!example.location().startsWith("2") || !"get".equals(operation.method()) || !operation.anonymous()) {
				continue;
			}
			Map<String, JsonNode> parameters = parametersFor(operation, example.name(), problems, example);
			EntityExchangeResult<String> result = get(operation, parameters, example.name(), null);
			if (result.getStatus().value() != Integer.parseInt(example.location())) {
				problems.add("Ejemplo " + example.label() + ": estado esperado " + example.location() + ", obtenido "
						+ result.getStatus().value());
				continue;
			}
			String difference = ExampleComparison.difference("", example.value(), parse(result.getResponseBody()),
					(expected, actual) -> false);
			if (difference != null) {
				problems.add("Ejemplo " + example.label() + " difiere de la API en " + difference);
			}
		}
		assertThat(problems).as("Ejemplos de GET que no se reproducen (%d)", problems.size()).isEmpty();
	}

	private void checkUuids(Example example, String text, List<String> problems) {
		Matcher matcher = UUID.matcher(text);
		while (matcher.find()) {
			String id = matcher.group().toLowerCase(Locale.ROOT);
			String[] parts = id.split("-");
			String table = TABLES.get(parts[1]);
			if (table == null) {
				problems.add("Ejemplo " + example.label() + " referencia " + id + " que no existe en la semilla");
			}
			else if (id.startsWith("5eed0000-")) {
				if (!exists(table, id)) {
					problems.add("Ejemplo " + example.label() + " referencia " + id + " que no existe en la semilla");
				}
			}
			else if (id.startsWith("ea000000-")) {
				if (exists(table, id)) {
					problems.add("Ejemplo " + example.label() + " usa " + id + ", reservado a recursos que crea el "
							+ "ejemplo, pero existe en la semilla");
				}
			}
			else {
				problems.add("Ejemplo " + example.label() + " referencia " + id + " que no existe en la semilla "
						+ "(los ID creados por un ejemplo usan el prefijo ea000000-)");
			}
		}
	}

	private void checkEmails(Example example, String text, boolean registration, Set<String> registered,
			List<String> problems) {
		Matcher matcher = EMAIL.matcher(text);
		while (matcher.find()) {
			String email = matcher.group().toLowerCase(Locale.ROOT);
			boolean existing = count("SELECT count(*) FROM users WHERE lower(email) = ?", email) > 0;
			if (registration) {
				if (!(email.endsWith(".example") || email.endsWith(".test"))) {
					problems.add("Ejemplo " + example.label() + " usa el correo de registro " + email
							+ ", que debe terminar en .example o .test");
				}
				else if (existing) {
					problems.add("Ejemplo " + example.label() + " usa el correo de registro " + email
							+ ", que ya existe en la semilla");
				}
			}
			else if (!existing && !registered.contains(email)) {
				problems.add("Ejemplo " + example.label() + " referencia " + email + " que no existe en la semilla");
			}
		}
	}

	private boolean exists(String table, String id) {
		return count("SELECT count(*) FROM " + table + " WHERE id = ?::uuid", id) > 0;
	}

	private int count(String sql, Object argument) {
		Integer count = this.jdbc.queryForObject(sql, Integer.class, argument);
		return (count == null) ? 0 : count;
	}

	private String login(String email) {
		EntityExchangeResult<String> result = this.client.post()
			.uri("/api/v1/auth/login")
			.header("Content-Type", "application/json")
			.body(Map.of("email", email, "password", PASSWORD))
			.exchange()
			.returnResult(String.class);
		assertThat(result.getStatus().value()).as("login de la semilla %s", email).isEqualTo(200);
		return parse(result.getResponseBody()).path("access_token").asString();
	}

	/**
	 * Llama a la operacion con los parametros dados; los de ruta que falten se toman del ejemplo del mismo nombre
	 * (o del unico que haya).
	 */
	private EntityExchangeResult<String> get(Operation operation, Map<String, JsonNode> query, String exampleName,
			String token) {
		Map<String, Object> pathVariables = new LinkedHashMap<>();
		for (JsonNode parameter : operation.node().path("parameters")) {
			if ("path".equals(parameter.path("in").asString())) {
				JsonNode value = query.containsKey(parameter.path("name").asString())
						? query.get(parameter.path("name").asString())
						: parameterExample(parameter, exampleName);
				pathVariables.put(parameter.path("name").asString(), value == null ? "" : text(value));
			}
		}
		// Los parametros de cabecera (p. ej. Guest-Cart-Token) viajan como cabecera, no como parametro de consulta.
		Map<String, JsonNode> queryParameters = new LinkedHashMap<>(query);
		Map<String, String> headers = new LinkedHashMap<>();
		for (JsonNode parameter : operation.node().path("parameters")) {
			String name = parameter.path("name").asString();
			if ("header".equals(parameter.path("in").asString()) && queryParameters.containsKey(name)) {
				headers.put(name, text(queryParameters.remove(name)));
			}
		}
		RestTestClient.RequestHeadersSpec<?> spec = this.client.get()
			.uri(builder -> uri(builder, operation, queryParameters, pathVariables));
		for (Map.Entry<String, String> header : headers.entrySet()) {
			spec = spec.header(header.getKey(), header.getValue());
		}
		if (token != null) {
			spec = spec.header("Authorization", "Bearer " + token);
		}
		return spec.exchange().returnResult(String.class);
	}

	private static URI uri(UriBuilder builder, Operation operation, Map<String, JsonNode> query,
			Map<String, Object> pathVariables) {
		UriBuilder target = builder.path(operation.path());
		query.forEach((name, value) -> {
			if (!pathVariables.containsKey(name)) {
				target.queryParam(name, text(value));
			}
		});
		return target.build(pathVariables);
	}

	/** Parametros de una operacion para reproducir el ejemplo de respuesta {@code exampleName}. */
	private static Map<String, JsonNode> parametersFor(Operation operation, String exampleName, List<String> problems,
			Example example) {
		Map<String, JsonNode> values = new LinkedHashMap<>();
		for (JsonNode parameter : operation.node().path("parameters")) {
			if (parameter.has("$ref")) {
				continue;
			}
			JsonNode value = parameterExample(parameter, exampleName);
			if (value != null) {
				values.put(parameter.path("name").asString(), value);
			}
			else if (parameter.path("required").asBoolean(false) && !parameter.path("examples").isEmpty()) {
				problems.add("Ejemplo " + example.label() + ": el parámetro obligatorio "
						+ parameter.path("name").asString() + " no tiene un ejemplo llamado " + exampleName);
			}
		}
		return values;
	}

	/**
	 * Ejemplo del parametro con el nombre dado; un parametro de ruta con un unico ejemplo lo usa siempre. Los de
	 * consulta solo se aplican cuando su ejemplo se llama igual, para no alterar otras respuestas.
	 */
	private static JsonNode parameterExample(JsonNode parameter, String exampleName) {
		JsonNode named = parameter.path("examples");
		if (named.has(exampleName)) {
			return named.get(exampleName).path("value");
		}
		if (named.size() == 1 && "path".equals(parameter.path("in").asString())) {
			return named.properties().iterator().next().getValue().path("value");
		}
		return null;
	}

	private static boolean isQueryParameter(Operation operation, Example example) {
		String name = example.location().substring("parameter:".length());
		for (JsonNode parameter : operation.node().path("parameters")) {
			if (name.equals(parameter.path("name").asString()) && "query".equals(parameter.path("in").asString())) {
				return "get".equals(operation.method());
			}
		}
		return false;
	}

	private static String text(JsonNode value) {
		if (value.isArray()) {
			List<String> items = new ArrayList<>();
			value.forEach(item -> items.add(text(item)));
			return String.join(",", items);
		}
		return value.isString() ? value.asString() : value.toString();
	}

	private static JsonNode parse(String body) {
		return (body == null || body.isBlank()) ? MAPPER.createObjectNode() : MAPPER.readTree(body);
	}

	/** Elementos de una pagina ({@code content}), de un arreglo o del mayor arreglo de un objeto. */
	private static int elements(JsonNode body) {
		if (body.isArray()) {
			return body.size();
		}
		int largest = 0;
		for (JsonNode field : body) {
			if (field.isArray()) {
				largest = Math.max(largest, field.size());
			}
		}
		return largest;
	}

	private static void collectStrings(JsonNode node, Set<String> strings) {
		if (node.isString()) {
			strings.add(node.asString());
		}
		else if (node.isObject() || node.isArray()) {
			node.forEach(child -> collectStrings(child, strings));
		}
	}

}
