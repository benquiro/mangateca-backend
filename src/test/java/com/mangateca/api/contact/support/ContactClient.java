package com.mangateca.api.contact.support;

import java.util.LinkedHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.json.JsonMapper;

/** Llamadas HTTP a las operaciones de contacto, para los IT de la US10. */
public final class ContactClient {

	public static final String SEND_URI = "/api/v1/contact-messages";

	public static final String ADMIN_URI = "/api/v1/admin/contact-messages";

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private final RestTestClient client;

	public ContactClient(RestTestClient client) {
		this.client = client;
	}

	public EntityExchangeResult<String> send(String name, String email, String subject, String message) {
		return send(null, name, email, subject, message, null, null, null);
	}

	public EntityExchangeResult<String> send(@Nullable String bearer, String name, String email, String subject,
			String message, @Nullable String orderId, @Nullable String productId, @Nullable String website) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("name", name);
		body.put("email", email);
		body.put("subject", subject);
		body.put("message", message);
		if (orderId != null) {
			body.put("orderId", orderId);
		}
		if (productId != null) {
			body.put("productId", productId);
		}
		if (website != null) {
			body.put("website", website);
		}
		return post(bearer, SEND_URI, MAPPER.writeValueAsString(body));
	}

	public EntityExchangeResult<String> post(String uri, String body) {
		return post(null, uri, body);
	}

	public EntityExchangeResult<String> post(@Nullable String bearer, String uri, String body) {
		RestTestClient.RequestBodySpec request = this.client.method(HttpMethod.POST)
			.uri(uri)
			.contentType(MediaType.APPLICATION_JSON);
		if (bearer != null) {
			request = request.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer);
		}
		return request.body(body).exchange().returnResult(String.class);
	}

	public EntityExchangeResult<String> list(@Nullable String bearer, String query) {
		return get(bearer, ADMIN_URI + query);
	}

	public EntityExchangeResult<String> get(@Nullable String bearer, String uri) {
		RestTestClient.RequestHeadersSpec<?> request = this.client.get().uri(uri);
		if (bearer != null) {
			request = request.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer);
		}
		return request.exchange().returnResult(String.class);
	}

	public EntityExchangeResult<String> updateStatus(@Nullable String bearer, String id, String body) {
		RestTestClient.RequestBodySpec request = this.client.put()
			.uri(ADMIN_URI + "/" + id + "/status")
			.contentType(MediaType.APPLICATION_JSON);
		if (bearer != null) {
			request = request.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer);
		}
		return request.body(body).exchange().returnResult(String.class);
	}

	public EntityExchangeResult<String> markHandled(@Nullable String bearer, String id) {
		return updateStatus(bearer, id, "{\"status\":\"HANDLED\"}");
	}

}
