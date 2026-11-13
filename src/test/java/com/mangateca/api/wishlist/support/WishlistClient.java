package com.mangateca.api.wishlist.support;

import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Llamadas HTTP a las rutas de la lista de deseos y los avisos para los IT del módulo. */
public final class WishlistClient {

	public static final String ITEMS_URI = "/api/v1/users/me/wishlist-items";

	public static final String PRODUCT_IDS_URI = "/api/v1/users/me/wishlist-product-ids";

	public static final String ALERTS_URI = "/api/v1/users/me/restock-alerts";

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private final RestTestClient client;

	public WishlistClient(RestTestClient client) {
		this.client = client;
	}

	public EntityExchangeResult<String> list(String query, @Nullable String token) {
		return exchange(HttpMethod.GET, withQuery(ITEMS_URI, query), null, token);
	}

	public EntityExchangeResult<String> add(UUID productId, @Nullable String token) {
		return exchange(HttpMethod.PUT, ITEMS_URI + "/" + productId, null, token);
	}

	public EntityExchangeResult<String> remove(UUID productId, @Nullable String token) {
		return exchange(HttpMethod.DELETE, ITEMS_URI + "/" + productId, null, token);
	}

	public EntityExchangeResult<String> productIds(String query, @Nullable String token) {
		return exchange(HttpMethod.GET, withQuery(PRODUCT_IDS_URI, query), null, token);
	}

	public EntityExchangeResult<String> alerts(String query, @Nullable String token) {
		return exchange(HttpMethod.GET, withQuery(ALERTS_URI, query), null, token);
	}

	public EntityExchangeResult<String> unreadCount(@Nullable String token) {
		return exchange(HttpMethod.GET, ALERTS_URI + "/unread-count", null, token);
	}

	public EntityExchangeResult<String> markRead(UUID alertId, @Nullable Object body, @Nullable String token) {
		return exchange(HttpMethod.PUT, ALERTS_URI + "/" + alertId + "/read-status", body, token);
	}

	public EntityExchangeResult<String> markAllRead(@Nullable Object body, @Nullable String token) {
		return exchange(HttpMethod.PUT, ALERTS_URI + "/read-status", body, token);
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
