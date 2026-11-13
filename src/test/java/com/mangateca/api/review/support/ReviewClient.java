package com.mangateca.api.review.support;

import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Llamadas HTTP a las rutas de reseñas para los IT del módulo; los cuerpos son JSON (texto u objeto serializable). */
public final class ReviewClient {

	public static final String ME_REVIEWS_URI = "/api/v1/users/me/reviews";

	public static final String ADMIN_REVIEWS_URI = "/api/v1/admin/reviews";

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private final RestTestClient client;

	public ReviewClient(RestTestClient client) {
		this.client = client;
	}

	public EntityExchangeResult<String> productReviews(UUID productId, String query, @Nullable String token) {
		return exchange(HttpMethod.GET, withQuery("/api/v1/products/" + productId + "/reviews", query), null, token);
	}

	public EntityExchangeResult<String> myReviews(String query, @Nullable String token) {
		return exchange(HttpMethod.GET, withQuery(ME_REVIEWS_URI, query), null, token);
	}

	public EntityExchangeResult<String> create(Object body, @Nullable String token) {
		return exchange(HttpMethod.POST, ME_REVIEWS_URI, body, token);
	}

	public EntityExchangeResult<String> update(UUID reviewId, Object body, @Nullable String token) {
		return exchange(HttpMethod.PUT, ME_REVIEWS_URI + "/" + reviewId, body, token);
	}

	public EntityExchangeResult<String> delete(UUID reviewId, @Nullable String token) {
		return exchange(HttpMethod.DELETE, ME_REVIEWS_URI + "/" + reviewId, null, token);
	}

	public EntityExchangeResult<String> reviewableProducts(String query, @Nullable String token) {
		return exchange(HttpMethod.GET, withQuery("/api/v1/users/me/reviewable-products", query), null, token);
	}

	public EntityExchangeResult<String> adminList(String query, @Nullable String token) {
		return exchange(HttpMethod.GET, withQuery(ADMIN_REVIEWS_URI, query), null, token);
	}

	public EntityExchangeResult<String> changeStatus(UUID reviewId, Object body, @Nullable String token) {
		return exchange(HttpMethod.PUT, ADMIN_REVIEWS_URI + "/" + reviewId + "/status", body, token);
	}

	/** Llamada arbitraria; un cuerpo {@code String} se envía tal cual y cualquier otro objeto se serializa a JSON. */
	public EntityExchangeResult<String> exchange(HttpMethod method, String uri, @Nullable Object body,
			@Nullable String token) {
		RestTestClient.RequestBodySpec request = client.method(method).uri(uri);
		if (token != null) {
			request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
		}
		if (body == null) {
			return request.exchange().returnResult(String.class);
		}
		return request.contentType(MediaType.APPLICATION_JSON).body(body).exchange().returnResult(String.class);
	}

	/** Cuerpo de la respuesta como árbol JSON. */
	public static JsonNode json(EntityExchangeResult<String> result) {
		return MAPPER.readTree(result.getResponseBody());
	}

	private static String withQuery(String uri, String query) {
		return query.isEmpty() ? uri : uri + "?" + query;
	}

}
