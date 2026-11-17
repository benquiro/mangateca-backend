package com.mangateca.api.platform.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.mangateca.api.platform.observability.CorrelationId;

/**
 * Contrato OpenAPI 3 publicado (FR-026): esquema bearer JWT aplicado globalmente y, desde la
 * feature 016, la cabecera de correlacion {@code X-Request-Id}.
 */
@Configuration(proxyBeanMethods = false)
class OpenApiConfiguration {

	private static final String BEARER_AUTH = "bearerAuth";

	private static final String REQUEST_ID = "RequestId";

	private static final String RETRY_AFTER = "RetryAfter";

	private static final String API_PREFIX = "/api/v1";

	private static final String REQUEST_ID_PATTERN = "^[A-Za-z0-9._-]{1,64}$";

	@Bean
	OpenAPI mangatecaOpenApi(@Value("${info.app.version:${project.version:0.0.1-SNAPSHOT}}") String version) {
		return new OpenAPI()
			.info(new Info().title("Mangateca API").version(version))
			.components(new Components().addSecuritySchemes(BEARER_AUTH,
					new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
			.addSecurityItem(new SecurityRequirement().addList(BEARER_AUTH));
	}

	/**
	 * Declara la respuesta 429 (feature 020, FR-023) en toda operacion bajo {@code /api/v1} que no la declare ya,
	 * con {@code Retry-After}. Corre antes que {@link #requestIdCustomizer()} para que ese 429 tambien lleve
	 * {@code X-Request-Id}.
	 */
	@Bean
	@Order(1)
	OpenApiCustomizer rateLimitCustomizer() {
		return new OrderedCustomizer(1, openApi -> {
			Components components = openApi.getComponents();
			if (components == null) {
				components = new Components();
				openApi.setComponents(components);
			}
			components.addHeaders(RETRY_AFTER, new Header().description("Segundos hasta que el cliente recupera cuota.")
				.schema(new IntegerSchema().minimum(BigDecimal.ONE)));
			if (openApi.getPaths() == null) {
				return;
			}
			openApi.getPaths().forEach((path, item) -> {
				if (path.startsWith(API_PREFIX)) {
					for (Operation operation : operations(item)) {
						addTooManyRequests(operation);
					}
				}
			});
		});
	}

	/** Declara el 415 (cuerpo con un {@code Content-Type} que no es JSON) en toda operacion con cuerpo bajo {@code /api/v1}. */
	@Bean
	@Order(1)
	OpenApiCustomizer unsupportedMediaTypeCustomizer() {
		return new OrderedCustomizer(1, openApi -> {
			if (openApi.getPaths() == null) {
				return;
			}
			openApi.getPaths().forEach((path, item) -> {
				if (path.startsWith(API_PREFIX)) {
					for (Operation operation : operations(item)) {
						addUnsupportedMediaType(operation);
					}
				}
			});
		});
	}

	private static void addUnsupportedMediaType(Operation operation) {
		if (operation.getRequestBody() == null || operation.getResponses() == null
				|| operation.getResponses().containsKey("415")) {
			return;
		}
		operation.getResponses()
			.addApiResponse("415", new ApiResponse().description("El cuerpo no es `application/json`.")
				.content(new Content().addMediaType("application/problem+json",
						new MediaType().schema(new Schema<>().$ref("#/components/schemas/ProblemDetail")))));
	}

	private static void addTooManyRequests(Operation operation) {
		if (operation.getResponses() == null) {
			operation.setResponses(new ApiResponses());
		}
		if (operation.getResponses().containsKey("429")) {
			return;
		}
		operation.getResponses()
			.addApiResponse("429", new ApiResponse().description("Demasiadas peticiones.")
				.content(new Content().addMediaType("application/problem+json",
						new MediaType().schema(new Schema<>().$ref("#/components/schemas/ProblemDetail"))))
				.addHeaderObject("Retry-After", new Header().$ref("#/components/headers/" + RETRY_AFTER)));
	}

	/** Declara {@code X-Request-Id} en cada operacion y respuesta bajo {@code /api/v1} y {@code requestId} en los errores. */
	@Bean
	@Order(2)
	OpenApiCustomizer requestIdCustomizer() {
		return new OrderedCustomizer(2, openApi -> {
			Components components = openApi.getComponents();
			if (components == null) {
				components = new Components();
				openApi.setComponents(components);
			}
			components.addParameters(REQUEST_ID, new Parameter().name(CorrelationId.HEADER)
				.in("header")
				.required(false)
				.description("Identificador de correlación opcional. Se reutiliza si es válido; si no, se genera uno.")
				.schema(new StringSchema().pattern(REQUEST_ID_PATTERN).maxLength(64)));
			components.addHeaders(REQUEST_ID, new Header()
				.description("Identificador de correlación de la petición; presente en todas las respuestas.")
				.schema(new StringSchema().maxLength(64)));
			Schema<?> problem = (components.getSchemas() == null) ? null : components.getSchemas().get("ProblemDetail");
			if (problem != null) {
				problem.addProperty(CorrelationId.MDC_KEY, new StringSchema().maxLength(64));
				ObjectSchema fieldError = new ObjectSchema();
				fieldError.addProperty("field", new StringSchema());
				fieldError.addProperty("message", new StringSchema());
				fieldError.setRequired(List.of("field", "message"));
				ArraySchema errors = new ArraySchema();
				errors.setItems(fieldError);
				errors.setDescription("Solo en los 400 de validación: un elemento por campo inválido.");
				problem.addProperty("errors", errors);
			}
			if (openApi.getPaths() == null) {
				return;
			}
			openApi.getPaths().forEach((path, item) -> {
				if (path.startsWith(API_PREFIX)) {
					for (Operation operation : operations(item)) {
						addRequestId(operation);
					}
				}
			});
		});
	}

	/**
	 * springdoc declara un campo anulable que referencia otro esquema como {@code {"type": "null", "$ref": ...}}, que
	 * ningún validador puede satisfacer (nulo y objeto a la vez). Se reescribe como {@code oneOf [$ref, null]}.
	 */
	@Bean
	@Order(3)
	OpenApiCustomizer nullableReferenceCustomizer() {
		return new OrderedCustomizer(3, openApi -> {
			Components components = openApi.getComponents();
			if (components == null || components.getSchemas() == null) {
				return;
			}
			components.getSchemas().values().forEach(OpenApiConfiguration::rewriteNullableReferences);
		});
	}

	@SuppressWarnings({ "rawtypes", "unchecked" })
	private static void rewriteNullableReferences(Schema<?> schema) {
		if (schema.getProperties() == null) {
			return;
		}
		Map<String, Schema> rewritten = new LinkedHashMap<>();
		schema.getProperties().forEach((name, property) -> rewritten.put(name, nullableReference(property)));
		schema.setProperties(rewritten);
	}

	@SuppressWarnings({ "rawtypes", "unchecked" })
	private static Schema nullableReference(Schema property) {
		if (property.getTypes() != null && property.getTypes().contains("null") && property.getEnum() != null
				&& !property.getEnum().contains(null)) {
			// Un enum anulable debe listar null: con type ["string", "null"] y sin null en enum, null no valida.
			List values = new java.util.ArrayList(property.getEnum());
			values.add(null);
			property.setEnum(values);
		}
		if (property.get$ref() == null || property.getTypes() == null || !property.getTypes().contains("null")) {
			return property;
		}
		Schema wrapper = new Schema<>();
		wrapper.setOneOf(List.of(new Schema<>().$ref(property.get$ref()), new Schema<>().types(Set.of("null"))));
		wrapper.setDescription(property.getDescription());
		return wrapper;
	}

	/**
	 * springdoc reordena los customizers por {@link Ordered} o por la anotacion de la clase del objeto, no por el
	 * {@code @Order} del metodo {@code @Bean}; una lambda no tiene ninguna. Este envoltorio hace explicito el orden
	 * respecto de {@link OpenApiExamplesCustomizer}, que necesita el 429 ya declarado.
	 */
	private record OrderedCustomizer(int order, OpenApiCustomizer delegate) implements OpenApiCustomizer, Ordered {

		@Override
		public void customise(OpenAPI openApi) {
			this.delegate.customise(openApi);
		}

		@Override
		public int getOrder() {
			return this.order;
		}

	}

	private static java.util.List<Operation> operations(PathItem item) {
		return item.readOperations();
	}

	private static void addRequestId(Operation operation) {
		operation.addParametersItem(new Parameter().$ref("#/components/parameters/" + REQUEST_ID));
		if (operation.getResponses() != null) {
			for (ApiResponse response : operation.getResponses().values()) {
				response.addHeaderObject(CorrelationId.HEADER, new Header().$ref("#/components/headers/" + REQUEST_ID));
			}
		}
	}

}
