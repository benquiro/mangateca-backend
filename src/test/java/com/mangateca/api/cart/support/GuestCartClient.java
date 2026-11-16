package com.mangateca.api.cart.support;

import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

/** Llamadas HTTP a las operaciones de {@code /api/v1/guest-carts} y de la fusión para los IT del carrito de invitado. */
public final class GuestCartClient {

	public static final String HEADER = "Guest-Cart-Token";

	public static final String GUEST_URI = "/api/v1/guest-carts";

	public static final String CURRENT_URI = GUEST_URI + "/current";

	public static final String MERGE_URI = "/api/v1/carts/me/merges";

	private final RestTestClient client;

	public GuestCartClient(RestTestClient client) {
		this.client = client;
	}

	public EntityExchangeResult<String> create(@Nullable UUID productId, int quantity) {
		String body = productId == null ? null
				: "{\"productId\":\"" + productId + "\",\"quantity\":" + quantity + "}";
		return exchange(HttpMethod.POST, GUEST_URI, body, null, null);
	}

	public EntityExchangeResult<String> get(@Nullable String guestToken) {
		return exchange(HttpMethod.GET, CURRENT_URI, null, guestToken, null);
	}

	public EntityExchangeResult<String> add(String guestToken, UUID productId, int quantity) {
		return exchange(HttpMethod.POST, CURRENT_URI + "/items",
				"{\"productId\":\"" + productId + "\",\"quantity\":" + quantity + "}", guestToken, null);
	}

	public EntityExchangeResult<String> setQuantity(String guestToken, UUID productId, int quantity) {
		return exchange(HttpMethod.PUT, CURRENT_URI + "/items/" + productId, "{\"quantity\":" + quantity + "}",
				guestToken, null);
	}

	public EntityExchangeResult<String> remove(String guestToken, UUID productId) {
		return exchange(HttpMethod.DELETE, CURRENT_URI + "/items/" + productId, null, guestToken, null);
	}

	public EntityExchangeResult<String> clear(String guestToken) {
		return exchange(HttpMethod.DELETE, CURRENT_URI + "/items", null, guestToken, null);
	}

	public EntityExchangeResult<String> merge(@Nullable String guestToken, @Nullable String bearer) {
		String body = guestToken == null ? "{}" : "{\"guestCartToken\":\"" + guestToken + "\"}";
		return exchange(HttpMethod.POST, MERGE_URI, body, null, bearer);
	}

	public EntityExchangeResult<String> exchange(HttpMethod method, String uri, @Nullable String body,
			@Nullable String guestToken, @Nullable String bearer) {
		RestTestClient.RequestBodySpec request = this.client.method(method).uri(uri);
		if (guestToken != null) {
			request = request.header(HEADER, guestToken);
		}
		if (bearer != null) {
			request = request.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer);
		}
		if (body == null) {
			return request.exchange().returnResult(String.class);
		}
		return request.contentType(MediaType.APPLICATION_JSON).body(body).exchange().returnResult(String.class);
	}

}
