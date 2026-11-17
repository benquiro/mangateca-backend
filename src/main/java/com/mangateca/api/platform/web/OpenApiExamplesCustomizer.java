package com.mangateca.api.platform.web;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.examples.Example;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Feature 026 (FR-015, FR-016, FR-031, R3, R6): inyecta en el contrato generado los ejemplos de
 * {@code classpath:openapi/examples/*.json}. Cada archivo indexa por {@code operationId} el ejemplo de la peticion
 * ({@code request}), de cada respuesta ({@code responses.<codigo>}) y de cada parametro
 * ({@code parameters.<nombre>}), como mapas {@code nombre -> {summary, value}}. {@code common.json} define los
 * ejemplos de 401, 403, 415, 429 y 503, que se registran en {@code components.examples} y se referencian en cada respuesta
 * con ese codigo que no tenga ejemplo propio; un ejemplo propio siempre gana.
 *
 * <p>
 * Tambien compone {@code info.description} (FR-021, FR-022): la guia {@code classpath:openapi/guide.md} seguida de una
 * seccion «Recorridos» generada desde {@code classpath:openapi/walkthroughs.json} y de los ejemplos ya inyectados
 * (operacion, peticion y respuesta de cada paso). Un paso que cita una operacion o un ejemplo inexistente falla al
 * generar el documento.
 *
 * <p>
 * Solo corre cuando springdoc genera el documento; en produccion {@code springdoc.api-docs.enabled=false}, asi que
 * nunca se invoca (FR-005). Un archivo que cita una operacion, un codigo o un parametro inexistente falla al
 * generar el documento, con el archivo y la clave.
 *
 * <p>
 * Orden: corre despues de los customizers de {@code OpenApiConfiguration} (429 y {@code X-Request-Id}), que
 * declaran su orden con {@code Ordered} (springdoc ignora el {@code @Order} de un metodo {@code @Bean}).
 */
@Component
@Order(3)
class OpenApiExamplesCustomizer implements OpenApiCustomizer {

	private static final String EXAMPLES_PATTERN = "classpath*:openapi/examples/*.json";

	private static final String COMMON_FILE = "common.json";

	private static final String EXAMPLE_REF = "#/components/examples/";

	private static final String API_PREFIX = "/api/v1";

	private static final String JSON = "application/json";

	/** Codigo de respuesta -> ejemplo comun que se referencia cuando la operacion no tiene uno propio. */
	private static final Map<String, String> COMMON_BY_STATUS = Map.of("401", "unauthorized", "403", "forbidden-role",
			"415", "unsupported-media-type", "429", "too-many-requests", "503", "payment-unavailable");

	private static final String GUIDE_FILE = "openapi/guide.md";

	private static final String WALKTHROUGHS_FILE = "openapi/walkthroughs.json";

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final JsonMapper PRETTY = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

	@Override
	public void customise(OpenAPI openApi) {
		Components components = openApi.getComponents();
		if (components == null) {
			components = new Components();
			openApi.setComponents(components);
		}
		List<Resource> files = exampleFiles();
		for (Resource file : files) {
			if (COMMON_FILE.equals(file.getFilename())) {
				registerCommon(components, file);
			}
		}
		Map<String, Located> operations = operationsById(openApi);
		for (Resource file : files) {
			if (!COMMON_FILE.equals(file.getFilename())) {
				applyFile(file, operations);
			}
		}
		referenceCommonExamples(openApi);
		composeDescription(openApi, operations);
	}

	private static List<Resource> exampleFiles() {
		try {
			List<Resource> files = new ArrayList<>(List.of(new PathMatchingResourcePatternResolver().getResources(EXAMPLES_PATTERN)));
			files.sort(Comparator.comparing(Resource::getFilename, Comparator.nullsFirst(Comparator.naturalOrder())));
			return files;
		}
		catch (IOException ex) {
			throw new IllegalStateException("No se pudieron listar los ejemplos de " + EXAMPLES_PATTERN, ex);
		}
	}

	private static JsonNode read(Resource file) {
		try (InputStream input = file.getInputStream()) {
			return MAPPER.readTree(input);
		}
		catch (IOException ex) {
			throw new IllegalStateException(file.getFilename() + ": no se pudo leer", ex);
		}
	}

	private static void registerCommon(Components components, Resource file) {
		for (Map.Entry<String, JsonNode> entry : read(file).properties()) {
			components.addExamples(entry.getKey(), example(entry.getValue()));
		}
	}

	/** Una operacion con su metodo HTTP y su ruta. */
	private record Located(String method, String path, Operation operation) {
	}

	private static Map<String, Located> operationsById(OpenAPI openApi) {
		Map<String, Located> operations = new LinkedHashMap<>();
		if (openApi.getPaths() != null) {
			for (Map.Entry<String, PathItem> path : openApi.getPaths().entrySet()) {
				if (path.getKey().startsWith(API_PREFIX)) {
					path.getValue().readOperationsMap().forEach((method, operation) -> operations
						.put(operation.getOperationId(), new Located(method.name(), path.getKey(), operation)));
				}
			}
		}
		return operations;
	}

	private static void applyFile(Resource file, Map<String, Located> operations) {
		String name = file.getFilename();
		for (Map.Entry<String, JsonNode> entry : read(file).properties()) {
			Located located = operations.get(entry.getKey());
			if (located == null) {
				throw new IllegalStateException(name + ": operationId inexistente '" + entry.getKey() + "'");
			}
			Operation operation = located.operation();
			String where = name + ": " + entry.getKey();
			JsonNode spec = entry.getValue();
			if (spec.has("request")) {
				applyRequest(operation, spec.get("request"), where);
			}
			for (Map.Entry<String, JsonNode> response : spec.path("responses").properties()) {
				applyResponse(operation, response.getKey(), response.getValue(), where);
			}
			for (Map.Entry<String, JsonNode> parameter : spec.path("parameters").properties()) {
				applyParameter(operation, parameter.getKey(), parameter.getValue(), where);
			}
		}
	}

	private static void applyRequest(Operation operation, JsonNode examples, String where) {
		MediaType media = (operation.getRequestBody() == null || operation.getRequestBody().getContent() == null) ? null
				: operation.getRequestBody().getContent().get(JSON);
		if (media == null) {
			throw new IllegalStateException(where + ": la operacion no tiene cuerpo " + JSON + " (request)");
		}
		media.setExamples(examples(examples));
	}

	private static void applyResponse(Operation operation, String status, JsonNode examples, String where) {
		ApiResponse response = (operation.getResponses() == null) ? null : operation.getResponses().get(status);
		if (response == null) {
			throw new IllegalStateException(where + ": la operacion no declara la respuesta " + status);
		}
		if (response.getContent() == null || response.getContent().isEmpty()) {
			throw new IllegalStateException(where + ": la respuesta " + status + " no tiene cuerpo");
		}
		for (MediaType media : response.getContent().values()) {
			media.setExamples(examples(examples));
		}
	}

	private static void applyParameter(Operation operation, String name, JsonNode examples, String where) {
		if (operation.getParameters() != null) {
			for (Parameter parameter : operation.getParameters()) {
				if (name.equals(parameter.getName())) {
					parameter.setExamples(examples(examples));
					return;
				}
			}
		}
		throw new IllegalStateException(where + ": la operacion no tiene el parametro '" + name + "'");
	}

	private static void referenceCommonExamples(OpenAPI openApi) {
		if (openApi.getPaths() == null) {
			return;
		}
		for (Map.Entry<String, PathItem> path : openApi.getPaths().entrySet()) {
			if (!path.getKey().startsWith(API_PREFIX)) {
				continue;
			}
			for (Operation operation : path.getValue().readOperations()) {
				if (operation.getResponses() != null) {
					COMMON_BY_STATUS.forEach((status, common) -> referenceCommon(operation.getResponses().get(status), common));
				}
			}
		}
	}

	private static void referenceCommon(ApiResponse response, String common) {
		if (response == null || response.getContent() == null) {
			return;
		}
		for (MediaType media : response.getContent().values()) {
			if (media.getExamples() == null || media.getExamples().isEmpty()) {
				Map<String, Example> examples = new LinkedHashMap<>();
				examples.put(common, new Example().$ref(EXAMPLE_REF + common));
				media.setExamples(examples);
			}
		}
	}

	private static void composeDescription(OpenAPI openApi, Map<String, Located> operations) {
		StringBuilder description = new StringBuilder(text(new ClassPathResource(GUIDE_FILE)).strip());
		JsonNode walkthroughs = read(new ClassPathResource(WALKTHROUGHS_FILE));
		description.append("\n\n## Recorridos\n\n").append("Cada recorrido encadena operaciones reales con los datos de ")
			.append("demostración: lo que devuelve un paso (un token, un identificador) se usa en los siguientes. ")
			.append("Las peticiones y respuestas son las mismas de los ejemplos de cada operación.\n");
		for (JsonNode walkthrough : walkthroughs) {
			String id = walkthrough.path("id").asString();
			description.append("\n### ").append(walkthrough.path("title").asString()).append("\n\n")
				.append(walkthrough.path("description").asString()).append("\n");
			int number = 0;
			for (JsonNode step : walkthrough.path("steps")) {
				number++;
				description.append(step(id, number, step, operations, openApi.getComponents()));
			}
		}
		if (openApi.getInfo() == null) {
			openApi.setInfo(new io.swagger.v3.oas.models.info.Info());
		}
		openApi.getInfo().setDescription(description.toString());
	}

	private static String step(String walkthrough, int number, JsonNode step, Map<String, Located> operations,
			Components components) {
		String operationId = step.path("operationId").asString();
		String example = step.path("example").asString();
		String status = String.valueOf(step.path("status").asInt());
		String where = WALKTHROUGHS_FILE + ": recorrido " + walkthrough + ", paso " + number + " (" + operationId + "/"
				+ example + ")";
		Located located = operations.get(operationId);
		if (located == null) {
			throw new IllegalStateException(where + ": operationId inexistente");
		}
		StringBuilder text = new StringBuilder("\n").append(number).append(". **`").append(operationId).append("`**: `")
			.append(located.method()).append(' ').append(located.path()).append('`');
		String as = step.path("as").asString("anonymous");
		text.append("anonymous".equals(as) ? ", sin token." : ", con `Authorization: Bearer <token-de-acceso>`.").append('\n');

		List<String> parameters = new ArrayList<>();
		if (located.operation().getParameters() != null) {
			for (Parameter parameter : located.operation().getParameters()) {
				Example named = (parameter.getExamples() == null) ? null : parameter.getExamples().get(example);
				if (named == null && parameter.getExamples() != null && parameter.getExamples().size() == 1
						&& "path".equals(parameter.getIn())) {
					named = parameter.getExamples().values().iterator().next();
				}
				if (named != null) {
					parameters.add("`" + parameter.getName() + "=" + scalar(resolve(named, components).getValue()) + "`");
				}
			}
		}
		if (!parameters.isEmpty()) {
			text.append("   Parámetros: ").append(String.join(", ", parameters)).append(".\n");
		}
		MediaType request = (located.operation().getRequestBody() == null
				|| located.operation().getRequestBody().getContent() == null) ? null
						: located.operation().getRequestBody().getContent().get(JSON);
		if (request != null) {
			Example named = (request.getExamples() == null) ? null : request.getExamples().get(example);
			if (named == null) {
				throw new IllegalStateException(where + ": la operación no tiene un ejemplo de petición '" + example + "'");
			}
			text.append("\n   Petición:\n\n").append(fence(resolve(named, components).getValue()));
		}
		ApiResponse response = (located.operation().getResponses() == null) ? null
				: located.operation().getResponses().get(status);
		if (response == null) {
			throw new IllegalStateException(where + ": la operación no declara la respuesta " + status);
		}
		if (response.getContent() == null || response.getContent().isEmpty()) {
			text.append("\n   Respuesta ").append(status).append(": sin cuerpo.\n");
		}
		else {
			MediaType media = response.getContent().values().iterator().next();
			Example named = (media.getExamples() == null) ? null : media.getExamples().get(example);
			if (named == null) {
				throw new IllegalStateException(where + ": la respuesta " + status + " no tiene un ejemplo '" + example + "'");
			}
			text.append("\n   Respuesta ").append(status).append(":\n\n").append(fence(resolve(named, components).getValue()));
		}
		step.path("capture").properties().forEach(capture -> text.append("\n   Conserve `").append(capture.getValue().asString())
			.append("` de la respuesta como `").append(capture.getKey()).append("` para los pasos siguientes.\n"));
		return text.toString();
	}

	private static Example resolve(Example example, Components components) {
		if (example.get$ref() != null && components != null && components.getExamples() != null) {
			Example target = components.getExamples().get(example.get$ref().substring(EXAMPLE_REF.length()));
			if (target != null) {
				return target;
			}
		}
		return example;
	}

	private static String scalar(Object value) {
		return (value == null) ? "" : String.valueOf(value);
	}

	/** Bloque de codigo JSON con la sangria de un elemento de lista numerada. */
	private static String fence(Object value) {
		String json = (value instanceof String text) ? PRETTY.writeValueAsString(text) : PRETTY.writeValueAsString(value);
		StringBuilder block = new StringBuilder("   ```json\n");
		json.lines().forEach(line -> block.append("   ").append(line).append('\n'));
		return block.append("   ```\n").toString();
	}

	private static String text(Resource resource) {
		try (InputStream input = resource.getInputStream()) {
			return new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
		}
		catch (IOException ex) {
			throw new IllegalStateException(resource.getFilename() + ": no se pudo leer", ex);
		}
	}

	private static Map<String, Example> examples(JsonNode named) {
		Map<String, Example> examples = new LinkedHashMap<>();
		for (Map.Entry<String, JsonNode> entry : named.properties()) {
			examples.put(entry.getKey(), example(entry.getValue()));
		}
		return examples;
	}

	private static Example example(JsonNode node) {
		Example example = new Example();
		if (node.has("summary")) {
			example.setSummary(node.get("summary").asString());
		}
		example.setValue(MAPPER.treeToValue(node.get("value"), Object.class));
		return example;
	}

}
