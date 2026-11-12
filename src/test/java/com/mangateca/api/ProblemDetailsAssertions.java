package com.mangateca.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Aserciones reutilizables para respuestas RFC 9457 Problem Details. El cuerpo se parsea
 * (no se buscan subcadenas de JSON compacto) para no depender del formato de
 * serializacion; solo las comprobaciones de "sin informacion interna" usan el cuerpo
 * crudo.
 */
public final class ProblemDetailsAssertions {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private ProblemDetailsAssertions() {
	}

	/**
	 * Devuelve el cuerpo sin {@code requestId} (distinto en cada peticion desde la feature 016) para
	 * comparar dos Problem Details que deben ser indistinguibles en todo lo demas.
	 */
	public static String withoutRequestId(String body) {
		tools.jackson.databind.node.ObjectNode node = (tools.jackson.databind.node.ObjectNode) MAPPER.readTree(body);
		node.remove("requestId");
		return node.toString();
	}

	/**
	 * Comprueba Content-Type, type, title, status, detail e instance, y que no se filtre
	 * informacion interna.
	 * @param result respuesta con cuerpo String
	 * @param expectedStatus codigo HTTP esperado
	 * @param expectedInstance ruta de la peticion, sin query
	 */
	public static void assertProblemDetails(EntityExchangeResult<String> result, int expectedStatus,
			String expectedInstance) {
		assertThat(result.getStatus().value()).isEqualTo(expectedStatus);
		assertProblemDetails(expectedStatus, result.getResponseHeaders().getContentType(),
				result.getResponseBody(), expectedInstance);
	}

	/**
	 * Variante para MockMvc/MockMvcTester: trabaja sobre (status, contentType, body). El
	 * status real de la respuesta debe comprobarse aparte; aqui se valida el campo
	 * {@code status} del cuerpo.
	 * @param expectedStatus codigo HTTP esperado
	 * @param contentType cabecera Content-Type de la respuesta (puede ser null)
	 * @param body cuerpo crudo
	 * @param expectedInstance ruta de la peticion, sin query
	 */
	public static void assertProblemDetails(int expectedStatus, MediaType contentType, String body,
			String expectedInstance) {
		assertThat(contentType).isNotNull();
		assertThat(contentType.isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)).isTrue();

		assertThat(body).isNotNull().isNotBlank();
		JsonNode json = MAPPER.readTree(body);
		assertThat(json.path("type").asString()).isEqualTo("about:blank");
		assertThat(json.path("title").asString()).isEqualTo(HttpStatus.valueOf(expectedStatus).getReasonPhrase());
		assertThat(json.path("status").isNumber()).isTrue();
		assertThat(json.path("status").asInt()).isEqualTo(expectedStatus);
		assertThat(json.path("detail").asString()).isNotBlank();
		assertThat(json.path("instance").asString()).isEqualTo(expectedInstance);
		assertThat(json.has("timestamp")).isFalse();
		assertThat(json.has("path")).isFalse();

		assertNoInternalInfo(body);
	}

	/**
	 * Comprueba que el cuerpo crudo no contiene trazas, nombres de excepcion, paquetes
	 * internos ni SQL.
	 * @param body cuerpo crudo de la respuesta
	 */
	public static void assertNoInternalInfo(String body) {
		assertThat(body).doesNotContain("trace", "stackTrace", "exception", "Exception", "java.", "jakarta.",
				"org.springframework", "SELECT");
	}

}
