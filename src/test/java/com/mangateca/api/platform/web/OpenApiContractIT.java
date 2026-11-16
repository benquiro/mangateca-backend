package com.mangateca.api.platform.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestcontainersConfiguration;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Feature 011 (FR-019..FR-024, SC-008, SC-009): el documento publicado coincide con la copia versionada
 * {@code docs/api/openapi.json} y cada operacion bajo {@code /api/v1} declara exito, errores y seguridad.
 * Regenerar: {@code ./mvnw test -Dtest=OpenApiContractIT -Dmangateca.openapi.update=true}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "springdoc.paths-to-exclude=/api/v1/probes/**")
@AutoConfigureRestTestClient
@Import(TestcontainersConfiguration.class)
class OpenApiContractIT {

	private static final Path CONTRACT = Path.of("docs", "api", "openapi.json");

	private static final String UPDATE_PROPERTY = "mangateca.openapi.update";

	private static final String PROBLEM_JSON = "application/problem+json";

	private static final List<String> HTTP_METHODS = List.of("get", "post", "put", "patch", "delete");

	/** Operaciones anonimas: las que abren hoy las cadenas de seguridad de identity, catalog e inventory. */
	private static final Set<String> ANONYMOUS = Set.of("POST /api/v1/auth/register", "POST /api/v1/auth/login",
			"POST /api/v1/auth/refresh", "POST /api/v1/auth/logout", "POST /api/v1/auth/password-recovery-requests",
			"POST /api/v1/auth/password-resets", "GET /api/v1/products",
			"GET /api/v1/products/{id}", "GET /api/v1/series", "GET /api/v1/series/{id}",
			"GET /api/v1/series/{id}/volumes", "GET /api/v1/genres", "GET /api/v1/authors",
			"GET /api/v1/publishers", "GET /api/v1/authors/{id}", "GET /api/v1/publishers/{id}", "GET /api/v1/search-suggestions",
			"GET /api/v1/products/{id}/related", "GET /api/v1/collections", "GET /api/v1/collections/{slug}",
			"GET /api/v1/product-facets", "GET /api/v1/stock-availabilities",
			"GET /api/v1/products/{productId}/reviews", "POST /api/v1/webhooks/payments",
			"POST /api/v1/guest-carts", "GET /api/v1/guest-carts/current", "POST /api/v1/guest-carts/current/items",
			"DELETE /api/v1/guest-carts/current/items", "PUT /api/v1/guest-carts/current/items/{productId}",
			"DELETE /api/v1/guest-carts/current/items/{productId}", "POST /api/v1/newsletter-subscriptions",
			"POST /api/v1/newsletter-subscription-confirmations", "POST /api/v1/newsletter-unsubscriptions",
			"POST /api/v1/contact-messages");

	private static final Set<String> ROLES = Set.of("CUSTOMER", "ADMIN");

	private static final ObjectMapper MAPPER = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

	@Autowired
	private RestTestClient client;

	@Test
	@DisplayName("FR-020 / SC-009: el documento publicado coincide con docs/api/openapi.json")
	void shouldMatchTheVersionedContract() throws IOException {
		ObjectNode published = published();
		if (Boolean.getBoolean(UPDATE_PROPERTY)) {
			Files.createDirectories(CONTRACT.getParent());
			Files.writeString(CONTRACT, MAPPER.writeValueAsString(published) + System.lineSeparator(),
					StandardCharsets.UTF_8);
		}
		assertThat(CONTRACT).as("docs/api/openapi.json (regenerar con -D%s=true)", UPDATE_PROPERTY).exists();
		JsonNode versioned = MAPPER.readTree(Files.readString(CONTRACT, StandardCharsets.UTF_8));

		String difference = firstDifference("", versioned, published);
		assertThat(difference)
			.as("El documento publicado difiere de docs/api/openapi.json en %s%s. Regenerar con: "
					+ "./mvnw test -Dtest=OpenApiContractIT -D%s=true", difference, affectedOperation(difference),
					UPDATE_PROPERTY)
			.isNull();
	}

	@Test
	@DisplayName("FR-021 / FR-022 / SC-008: cada operacion declara exito, errores problem+json y la seguridad esperada")
	void shouldDeclareSuccessErrorsAndSecurityOnEveryOperation() {
		JsonNode document = published();
		List<String> violations = new ArrayList<>();
		int operations = 0;
		for (String path : document.get("paths").propertyNames()) {
			if (!path.startsWith("/api/v1")) {
				continue;
			}
			for (String method : HTTP_METHODS) {
				JsonNode operation = document.get("paths").get(path).get(method);
				if (operation == null) {
					continue;
				}
				operations++;
				audit(method.toUpperCase(java.util.Locale.ROOT) + " " + path, operation, violations);
			}
		}
		assertThat(operations).as("operaciones auditadas").isGreaterThan(60);
		assertThat(document.at("/security/0/bearerAuth").isArray()).as("requisito global bearerAuth").isTrue();
		JsonNode retryAfter = document.at("/components/headers/RetryAfter/schema");
		assertThat(retryAfter.path("type").asString()).as("RetryAfter.type").isEqualTo("integer");
		assertThat(retryAfter.path("minimum").asInt()).as("RetryAfter.minimum").isEqualTo(1);
		assertThat(document.at("/paths/~1api~1v1~1users~1me~1password/put/responses/429/description").asString())
			.as("el 429 de bloqueo de cuenta conserva su descripcion")
			.isEqualTo("Cuenta bloqueada temporalmente; no se evalúa la contraseña.");
		assertThat(violations).as("Violaciones del contrato (una por operacion)").isEmpty();
	}

	private void audit(String operationName, JsonNode operation, List<String> violations) {
		JsonNode responses = operation.path("responses");
		boolean success = false;
		boolean clientError = false;
		List<String> problems = new ArrayList<>();
		for (String code : responses.propertyNames()) {
			if (code.startsWith("2")) {
				success = true;
			}
			if (code.startsWith("4")) {
				clientError = true;
				if (!responses.get(code).path("content").has(PROBLEM_JSON)) {
					problems.add(code + " sin " + PROBLEM_JSON);
				}
			}
		}
		JsonNode tooMany = responses.path("429");
		if (!tooMany.path("content").has(PROBLEM_JSON)) {
			problems.add("429 sin " + PROBLEM_JSON + " (feature 020, FR-023)");
		}
		if (!tooMany.path("headers").has("Retry-After")) {
			problems.add("429 sin cabecera Retry-After (feature 020, FR-023)");
		}
		if (!success) {
			problems.add("sin respuesta 2xx");
		}
		if (!clientError) {
			problems.add("sin respuesta 4xx");
		}
		boolean anonymous = ANONYMOUS.contains(operationName);
		JsonNode security = operation.get("security");
		if (anonymous && !(security != null && security.isArray() && security.isEmpty())) {
			problems.add("deberia declarar security: []");
		}
		if (!anonymous && security != null && !onlyBearerAuthWithRoles(security)) {
			problems.add("security propio solo con bearerAuth y roles CUSTOMER/ADMIN");
		}
		if (!problems.isEmpty()) {
			violations.add(operationName + ": " + String.join("; ", problems));
		}
	}

	/**
	 * Feature 026 (R15): una operacion no anonima hereda {@code bearerAuth} o lo declara con el rol que exige; cada
	 * elemento del requisito es una alternativa con solo {@code bearerAuth} y roles conocidos.
	 */
	private static boolean onlyBearerAuthWithRoles(JsonNode security) {
		if (!security.isArray() || security.isEmpty()) {
			return false;
		}
		for (JsonNode requirement : security) {
			if (!requirement.isObject() || requirement.size() != 1 || !requirement.has("bearerAuth")) {
				return false;
			}
			JsonNode roles = requirement.get("bearerAuth");
			if (!roles.isArray() || roles.isEmpty()) {
				return false;
			}
			for (JsonNode role : roles) {
				if (!ROLES.contains(role.asString())) {
					return false;
				}
			}
		}
		return true;
	}

	private ObjectNode published() {
		EntityExchangeResult<String> result = this.client.get().uri("/v3/api-docs").exchange().returnResult(String.class);
		assertThat(result.getStatus().value()).isEqualTo(200);
		ObjectNode document = (ObjectNode) MAPPER.readTree(result.getResponseBody());
		document.remove("servers");
		return document;
	}

	/**
	 * Feature 026 (FR-025): la operacion afectada ({@code (operación GET /api/v1/products)}) cuando el puntero cae
	 * bajo {@code /paths/<ruta>/<metodo>}; vacio si el cambio esta en otra parte del documento.
	 */
	private static String affectedOperation(String pointer) {
		String[] parts = (pointer == null) ? new String[0] : pointer.split("/");
		if (parts.length >= 4 && "paths".equals(parts[1]) && HTTP_METHODS.contains(parts[3])) {
			String path = parts[2].replace("~1", "/").replace("~0", "~");
			return " (operación " + parts[3].toUpperCase(java.util.Locale.ROOT) + " " + path + ")";
		}
		return "";
	}

	/** Primer puntero JSON en el que difieren los dos arboles, o {@code null} si son iguales. */
	private static String firstDifference(String pointer, JsonNode expected, JsonNode actual) {
		if (expected.isObject() && actual.isObject()) {
			for (String name : expected.propertyNames()) {
				String child = pointer + "/" + name.replace("~", "~0").replace("/", "~1");
				if (!actual.has(name)) {
					return child;
				}
				String difference = firstDifference(child, expected.get(name), actual.get(name));
				if (difference != null) {
					return difference;
				}
			}
			for (String name : actual.propertyNames()) {
				if (!expected.has(name)) {
					return pointer + "/" + name.replace("~", "~0").replace("/", "~1");
				}
			}
			return null;
		}
		if (expected.isArray() && actual.isArray()) {
			int size = Math.max(expected.size(), actual.size());
			for (int i = 0; i < size; i++) {
				if (i >= expected.size() || i >= actual.size()) {
					return pointer + "/" + i;
				}
				String difference = firstDifference(pointer + "/" + i, expected.get(i), actual.get(i));
				if (difference != null) {
					return difference;
				}
			}
			return null;
		}
		return expected.equals(actual) ? null : (pointer.isEmpty() ? "/" : pointer);
	}

}
