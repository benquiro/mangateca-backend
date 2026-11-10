package com.mangateca.api.cart.support;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Llamadas HTTP a las cinco operaciones de {@code /api/v1/carts/me} para los IT del carrito. */
public final class CartClient {

	public static final String CART_URI = "/api/v1/carts/me";

	public static final String ITEMS_URI = CART_URI + "/items";

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private final RestTestClient client;

	public CartClient(RestTestClient client) {
		this.client = client;
	}

	public EntityExchangeResult<String> get(@Nullable String token) {
		return exchange(HttpMethod.GET, CART_URI, null, token);
	}

	public EntityExchangeResult<String> add(UUID productId, int quantity, @Nullable String token) {
		return exchange(HttpMethod.POST, ITEMS_URI,
				"{\"productId\":\"" + productId + "\",\"quantity\":" + quantity + "}", token);
	}

	public EntityExchangeResult<String> setQuantity(UUID productId, int quantity, @Nullable String token) {
		return exchange(HttpMethod.PUT, itemUri(productId), "{\"quantity\":" + quantity + "}", token);
	}

	public EntityExchangeResult<String> remove(UUID productId, @Nullable String token) {
		return exchange(HttpMethod.DELETE, itemUri(productId), null, token);
	}

	public EntityExchangeResult<String> clear(@Nullable String token) {
		return exchange(HttpMethod.DELETE, ITEMS_URI, null, token);
	}

	public EntityExchangeResult<String> exchange(HttpMethod method, String uri, @Nullable String body,
			@Nullable String token) {
		RestTestClient.RequestBodySpec request = this.client.method(method).uri(uri);
		if (token != null) {
			request = request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
		}
		if (body == null) {
			return request.exchange().returnResult(String.class);
		}
		return request.contentType(MediaType.APPLICATION_JSON).body(body).exchange().returnResult(String.class);
	}

	public static String itemUri(UUID productId) {
		return ITEMS_URI + "/" + productId;
	}

	public static JsonNode json(EntityExchangeResult<String> result) {
		String body = result.getResponseBody();
		return MAPPER.readTree(body == null ? "{}" : body);
	}

	/** {@code productId} de las líneas de la respuesta, en su orden. */
	public static List<String> productIds(JsonNode cart) {
		List<String> ids = new ArrayList<>();
		for (JsonNode item : cart.path("items")) {
			ids.add(item.path("productId").asString());
		}
		return ids;
	}

	/** Línea de la respuesta para el producto, o un nodo ausente. */
	public static JsonNode item(JsonNode cart, UUID productId) {
		for (JsonNode item : cart.path("items")) {
			if (item.path("productId").asString().equals(productId.toString())) {
				return item;
			}
		}
		return cart.path("missing-item");
	}

	public static List<String> errorFields(JsonNode problem) {
		List<String> fields = new ArrayList<>();
		for (JsonNode error : problem.path("errors")) {
			fields.add(error.path("field").asString());
		}
		return fields;
	}

}
