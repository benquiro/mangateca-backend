package com.mangateca.api.audit.support;

import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Cliente de la consulta {@code GET /api/v1/admin/audit-entries} para los IT. */
public final class AuditTestClient {

	public static final String PATH = "/api/v1/admin/audit-entries";

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private final RestTestClient client;

	public AuditTestClient(RestTestClient client) {
		this.client = client;
	}

	/** Consulta con el token dado (o sin token si es nulo) y la query, sin {@code ?} inicial (puede ser vacía). */
	public EntityExchangeResult<String> list(String token, String query) {
		RestTestClient.RequestHeadersSpec<?> request = this.client.get()
			.uri(query.isEmpty() ? PATH : PATH + "?" + query);
		if (token != null) {
			request = request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
		}
		return request.exchange().returnResult(String.class);
	}

	/** Consulta esperando 200 y devuelve el cuerpo deserializado. */
	public JsonNode listOk(String token, String query) {
		EntityExchangeResult<String> result = list(token, query);
		if (result.getStatus().value() != 200) {
			throw new AssertionError("se esperaba 200 y fue " + result.getStatus().value() + ": "
					+ result.getResponseBody());
		}
		return json(result);
	}

	public static JsonNode json(EntityExchangeResult<String> result) {
		return MAPPER.readTree(result.getResponseBody());
	}

}
