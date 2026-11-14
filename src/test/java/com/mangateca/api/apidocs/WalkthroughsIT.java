package com.mangateca.api.apidocs;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.util.UriBuilder;

import com.mangateca.api.TestcontainersConfiguration;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Feature 026 (FR-017, FR-022, FR-030, US3-2, US3-3, US5-6): ejecuta cada recorrido de
 * {@code src/main/resources/openapi/walkthroughs.json} contra la API real con la semilla cargada, con las peticiones y
 * parametros de los ejemplos, y compara cada respuesta con su ejemplo: estado, esquema y valores (salvo fechas y lo que
 * el recorrido captura o la API genera).
 *
 * <p>
 * Encadenamiento: {@code capture} guarda el valor real de un puntero JSON de la respuesta; los pasos siguientes usan
 * ese valor donde el ejemplo tenga el valor de la respuesta de ejemplo (p. ej. el token marcador
 * {@code <token-de-acceso>}). Los ID que genera la API ({@code ea000000-...} en el ejemplo) se aprenden de la respuesta
 * y se sustituyen igual. Un valor reservado ({@code ea000000-...} o marcador {@code <...>}) en una peticion que ningun
 * paso anterior devolvio hace fallar el recorrido.
 *
 * <p>
 * Contexto y base propios (R7): la propiedad {@code mangateca.apidocs.walkthroughs-it} lo distingue de
 * {@code SeedDataIT} y {@code ApiExamplesSeedIT}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = { "mangateca.seed.enabled=true", "mangateca.apidocs.walkthroughs-it=true" })
@AutoConfigureRestTestClient
@Import(TestcontainersConfiguration.class)
class WalkthroughsIT {

	private static final Path CONTRACT = Path.of("docs", "api", "openapi.json");

	private static final Path WALKTHROUGHS = Path.of("src", "main", "resources", "openapi", "walkthroughs.json");

	/** FR-022. */
	private static final List<String> REQUIRED = List.of("registro-e-inicio-de-sesion", "explorar-catalogo",
			"carrito-y-compra", "resenas", "lista-de-deseos-y-alertas");

	private static final Pattern RESERVED_UUID = Pattern
		.compile("ea000000-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

	private static final Pattern PLACEHOLDER = Pattern.compile("<[^<>]+>");

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	@Autowired
	private RestTestClient client;

	/** Un recorrido de {@code walkthroughs.json}. */
	record Walkthrough(String id, String title, String description, List<Step> steps) {
	}

	/**
	 * Un paso: la operacion, el ejemplo (de peticion, parametros y respuesta), el estado esperado, la cuenta ({@code as}:
	 * {@code anonymous} o el nombre de una captura con un token) y las capturas.
	 */
	record Step(String operationId, String example, int status, String as, Map<String, String> capture) {

		Step {
			as = (as == null) ? "anonymous" : as;
			capture = (capture == null) ? Map.of() : capture;
		}

	}

	private record Operation(String method, String path, JsonNode node, String pointer) {
	}

	@Test
	@DisplayName("FR-022: existen los cinco recorridos obligatorios, con un identificador unico")
	void shouldDefineTheRequiredWalkthroughs() throws IOException {
		List<String> ids = walkthroughs().stream().map(Walkthrough::id).toList();
		assertThat(ids).as("recorridos definidos").containsAll(REQUIRED).doesNotHaveDuplicates();
	}

	@TestFactory
	@DisplayName("FR-017 / FR-030: cada recorrido se ejecuta contra la API y cada respuesta coincide con su ejemplo")
	Stream<DynamicTest> shouldRunEveryWalkthrough() throws IOException {
		JsonNode full = MAPPER.readTree(Files.readString(CONTRACT, StandardCharsets.UTF_8));
		JsonNode contract = ContractProjection.publicContract(full, "1.0.0");
		Map<String, Operation> operations = operations(contract);
		ExampleSchemas schemas = new ExampleSchemas(contract);
		return walkthroughs().stream()
			.map(walkthrough -> DynamicTest.dynamicTest(walkthrough.id(),
					() -> run(walkthrough, operations, schemas)));
	}

	private void run(Walkthrough walkthrough, Map<String, Operation> operations, ExampleSchemas schemas) {
		// Valor del ejemplo -> valor real, aprendido de las respuestas anteriores.
		Map<String, String> substitutions = new LinkedHashMap<>();
		// Nombre de captura -> valor real.
		Map<String, String> captured = new LinkedHashMap<>();
		int number = 0;
		for (Step step : walkthrough.steps()) {
			number++;
			String where = "Recorrido " + walkthrough.id() + ", paso " + number + " (" + step.operationId() + "/"
					+ step.example() + "): ";
			Operation operation = operations.get(step.operationId());
			assertThat(operation).as(where + "la operación no existe en el contrato público").isNotNull();

			Map<String, JsonNode> parameters = parameters(operation, step.example());
			JsonNode body = requestBody(operation, step.example(), where);
			assertNoUnsourcedValues(where, parameters, body, substitutions);

			EntityExchangeResult<String> result = send(operation, parameters, body, step, substitutions, captured,
					where);
			assertThat(result.getStatus().value())
				.as(where + "estado esperado " + step.status() + ", obtenido " + result.getStatus().value() + " "
						+ result.getResponseBody())
				.isEqualTo(step.status());

			JsonNode expected = responseExample(operation, step, where);
			JsonNode actual = parse(result.getResponseBody());
			if (expected != null) {
				// Defecto preexistente del contrato: los campos anulables no publican null en su esquema, asi que
				// se validan sin los null (ExampleComparison tolera igual los null ausentes del ejemplo).
				List<String> errors = schemas.validate(responseSchemaPointer(operation, step.status()),
						withoutNulls(actual));
				assertThat(errors).as(where + "la respuesta no cumple su esquema").isEmpty();
				learn(expected, actual, substitutions);
				String difference = ExampleComparison.difference("", expected, actual,
						(left, right) -> isPlaceholder(left) || right.equals(substitutions.get(left))
								|| matchesGenerated(left, right));
				assertThat(difference).as(where + "difiere del ejemplo en " + difference).isNull();
			}
			capture(step, expected, actual, substitutions, captured, where);
		}
	}

	private static JsonNode withoutNulls(JsonNode node) {
		JsonNode copy = node.deepCopy();
		removeNulls(copy);
		return copy;
	}

	private static void removeNulls(JsonNode node) {
		if (node instanceof ObjectNode object) {
			List<String> nulls = object.properties()
				.stream()
				.filter(property -> property.getValue().isNull())
				.map(Map.Entry::getKey)
				.toList();
			object.remove(nulls);
			object.properties().forEach(property -> removeNulls(property.getValue()));
		}
		else if (node.isArray()) {
			node.forEach(WalkthroughsIT::removeNulls);
		}
	}

	/** Aprende los ID generados por la API: {@code ea000000-...} del ejemplo -> el UUID real en la misma posicion. */
	private static void learn(JsonNode expected, JsonNode actual, Map<String, String> substitutions) {
		if (expected.isString() && actual.isString()) {
			if (RESERVED_UUID.matcher(expected.asString()).matches()) {
				String previous = substitutions.putIfAbsent(expected.asString(), actual.asString());
				assertThat(previous == null || previous.equals(actual.asString()))
					.as("el ID " + expected.asString() + " del ejemplo corresponde a dos valores reales distintos")
					.isTrue();
			}
		}
		else if (expected.isObject() && actual.isObject()) {
			expected.properties()
				.forEach(property -> {
					if (actual.has(property.getKey())) {
						learn(property.getValue(), actual.get(property.getKey()), substitutions);
					}
				});
		}
		else if (expected.isArray() && actual.isArray()) {
			for (int i = 0; i < Math.min(expected.size(), actual.size()); i++) {
				learn(expected.get(i), actual.get(i), substitutions);
			}
		}
	}

	private static void capture(Step step, JsonNode expected, JsonNode actual, Map<String, String> substitutions,
			Map<String, String> captured, String where) {
		for (Map.Entry<String, String> entry : step.capture().entrySet()) {
			JsonNode real = actual.at(entry.getValue());
			assertThat(real.isMissingNode()).as(where + "la captura " + entry.getKey() + " apunta a "
					+ entry.getValue() + ", que no existe en la respuesta").isFalse();
			captured.put(entry.getKey(), real.asString());
			if (expected != null) {
				JsonNode example = expected.at(entry.getValue());
				if (example.isString()) {
					substitutions.put(example.asString(), real.asString());
				}
			}
		}
	}

	/** FR-017: un valor reservado o marcador de la peticion debe venir de un paso anterior. */
	private static void assertNoUnsourcedValues(String where, Map<String, JsonNode> parameters, JsonNode body,
			Map<String, String> substitutions) {
		List<String> texts = new ArrayList<>();
		parameters.values().forEach(value -> collect(value, texts));
		if (body != null) {
			collect(body, texts);
		}
		for (String text : texts) {
			Matcher reserved = RESERVED_UUID.matcher(text);
			while (reserved.find()) {
				assertThat(substitutions).as(where + "valor sin origen: " + reserved.group()
						+ " no lo devolvió ningún paso anterior")
					.containsKey(reserved.group());
			}
			Matcher placeholder = PLACEHOLDER.matcher(text);
			while (placeholder.find()) {
				assertThat(substitutions).as(where + "valor sin origen: " + placeholder.group()
						+ " no lo devolvió ningún paso anterior")
					.containsKey(placeholder.group());
			}
		}
	}

	private static void collect(JsonNode node, List<String> texts) {
		if (node.isString()) {
			texts.add(node.asString());
		}
		else if (node.isObject() || node.isArray()) {
			node.forEach(child -> collect(child, texts));
		}
	}

	private EntityExchangeResult<String> send(Operation operation, Map<String, JsonNode> parameters, JsonNode body,
			Step step, Map<String, String> substitutions, Map<String, String> captured, String where) {
		Map<String, Object> pathVariables = new LinkedHashMap<>();
		Map<String, String> query = new LinkedHashMap<>();
		Map<String, String> headerValues = new LinkedHashMap<>();
		for (JsonNode parameter : operation.node().path("parameters")) {
			String name = parameter.path("name").asString();
			if (!parameters.containsKey(name)) {
				continue;
			}
			String value = substitute(text(parameters.get(name)), substitutions);
			if ("path".equals(parameter.path("in").asString())) {
				pathVariables.put(name, value);
			}
			else if ("query".equals(parameter.path("in").asString())) {
				query.put(name, value);
			}
			else if ("header".equals(parameter.path("in").asString())) {
				headerValues.put(name, value);
			}
		}
		RestTestClient.RequestBodySpec spec = this.client.method(HttpMethod.valueOf(operation.method().toUpperCase()))
			.uri(builder -> uri(builder, operation, query, pathVariables));
		headerValues.forEach(spec::header);
		if (!"anonymous".equals(step.as())) {
			String token = captured.get(step.as());
			assertThat(token).as(where + "valor sin origen: la cuenta '" + step.as()
					+ "' no es una captura de un paso anterior").isNotNull();
			spec.header("Authorization", "Bearer " + token);
		}
		if (body != null) {
			spec.header("Content-Type", "application/json");
			spec.body(substitute(body, substitutions).toString());
		}
		return spec.exchange().returnResult(String.class);
	}

	private static URI uri(UriBuilder builder, Operation operation, Map<String, String> query,
			Map<String, Object> pathVariables) {
		UriBuilder target = builder.path(operation.path());
		query.forEach(target::queryParam);
		return target.build(pathVariables);
	}

	private static String substitute(String value, Map<String, String> substitutions) {
		String result = value;
		for (Map.Entry<String, String> entry : substitutions.entrySet()) {
			result = result.replace(entry.getKey(), entry.getValue());
		}
		return result;
	}

	private static JsonNode substitute(JsonNode node, Map<String, String> substitutions) {
		if (node.isString()) {
			return JsonNodeFactory.instance.stringNode(substitute(node.asString(), substitutions));
		}
		if (node.isObject()) {
			ObjectNode copy = MAPPER.createObjectNode();
			node.properties().forEach(property -> copy.set(property.getKey(), substitute(property.getValue(), substitutions)));
			return copy;
		}
		if (node.isArray()) {
			ArrayNode copy = MAPPER.createArrayNode();
			node.forEach(child -> copy.add(substitute(child, substitutions)));
			return copy;
		}
		return node;
	}

	/**
	 * Un texto con un ID reservado embebido ({@code sim_ea000000-...}, la referencia de la pasarela simulada) equivale a
	 * cualquier texto igual con un UUID en su lugar: la API genera el valor real.
	 */
	private static boolean matchesGenerated(String expected, String actual) {
		Matcher reserved = RESERVED_UUID.matcher(expected);
		StringBuilder regex = new StringBuilder();
		int last = 0;
		boolean found = false;
		while (reserved.find()) {
			found = true;
			regex.append(Pattern.quote(expected.substring(last, reserved.start()))).append("[0-9a-fA-F-]{36}");
			last = reserved.end();
		}
		if (!found) {
			return false;
		}
		regex.append(Pattern.quote(expected.substring(last)));
		return actual.matches(regex.toString());
	}

	private static boolean isPlaceholder(String value) {
		return PLACEHOLDER.matcher(value).matches();
	}

	/** Ejemplos de parametros con el nombre del paso; un parametro de ruta con un unico ejemplo lo usa siempre. */
	private static Map<String, JsonNode> parameters(Operation operation, String example) {
		Map<String, JsonNode> values = new LinkedHashMap<>();
		for (JsonNode parameter : operation.node().path("parameters")) {
			JsonNode named = parameter.path("examples");
			if (named.has(example)) {
				values.put(parameter.path("name").asString(), named.get(example).path("value"));
			}
			else if (named.size() == 1 && "path".equals(parameter.path("in").asString())) {
				values.put(parameter.path("name").asString(), named.properties().iterator().next().getValue().path("value"));
			}
		}
		return values;
	}

	private static JsonNode requestBody(Operation operation, String example, String where) {
		JsonNode content = operation.node().path("requestBody").path("content");
		if (content.isMissingNode() || content.isEmpty()) {
			return null;
		}
		JsonNode named = content.properties().iterator().next().getValue().path("examples").path(example);
		assertThat(named.isMissingNode()).as(where + "la operación no tiene un ejemplo de petición '" + example + "'")
			.isFalse();
		return resolve(named).path("value");
	}

	/** Ejemplo de respuesta del estado esperado, o {@code null} si la respuesta no tiene cuerpo. */
	private static JsonNode responseExample(Operation operation, Step step, String where) {
		JsonNode content = operation.node().path("responses").path(String.valueOf(step.status())).path("content");
		if (content.isMissingNode() || content.isEmpty()) {
			return null;
		}
		JsonNode named = content.properties().iterator().next().getValue().path("examples").path(step.example());
		assertThat(named.isMissingNode()).as(where + "la respuesta " + step.status() + " no tiene un ejemplo '"
				+ step.example() + "'")
			.isFalse();
		return resolve(named).path("value");
	}

	private static JsonNode resolve(JsonNode example) {
		return example;
	}

	private static String responseSchemaPointer(Operation operation, int status) {
		JsonNode content = operation.node().path("responses").path(String.valueOf(status)).path("content");
		return operation.pointer() + "/responses/" + status + "/content/"
				+ content.propertyNames().iterator().next().replace("~", "~0").replace("/", "~1") + "/schema";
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

	private static Map<String, Operation> operations(JsonNode contract) {
		Map<String, Operation> operations = new LinkedHashMap<>();
		for (Map.Entry<String, JsonNode> path : contract.get("paths").properties()) {
			for (Map.Entry<String, JsonNode> operation : path.getValue().properties()) {
				if (operation.getValue().has("operationId")) {
					operations.put(operation.getValue().get("operationId").asString(), new Operation(operation.getKey(),
							path.getKey(), operation.getValue(),
							"/paths/" + path.getKey().replace("~", "~0").replace("/", "~1") + "/" + operation.getKey()));
				}
			}
		}
		return operations;
	}

	private static List<Walkthrough> walkthroughs() throws IOException {
		return MAPPER.readValue(Files.readString(WALKTHROUGHS, StandardCharsets.UTF_8),
				new TypeReference<List<Walkthrough>>() {
				});
	}

}
