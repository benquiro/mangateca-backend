package com.mangateca.api.order.support;

import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Llamadas HTTP a {@code /api/v1/orders} y {@code /api/v1/admin/orders} para los IT de órdenes. */
public final class OrderClient {

	public static final String ORDERS_URI = "/api/v1/orders";

	public static final String ADMIN_ORDERS_URI = "/api/v1/admin/orders";

	public static final String ADMIN_REPORTS_URI = "/api/v1/admin/reports";

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private final RestTestClient client;

	public OrderClient(RestTestClient client) {
		this.client = client;
	}

	/** Crea la orden desde el carrito con la dirección dada como JSON (ver {@link #validAddress()}). */
	public EntityExchangeResult<String> place(long expectedTotal, String address, @Nullable String token) {
		return exchange(HttpMethod.POST, ORDERS_URI,
				"{\"expectedTotal\":" + expectedTotal + ",\"shippingAddress\":" + address + "}", token);
	}

	/** Listado del cliente; {@code query} sin {@code ?} (por ejemplo {@code "status=PAID&page=0"}) o vacío. */
	public EntityExchangeResult<String> list(String query, @Nullable String token) {
		return exchange(HttpMethod.GET, withQuery(ORDERS_URI, query), null, token);
	}

	public EntityExchangeResult<String> get(UUID orderId, @Nullable String token) {
		return exchange(HttpMethod.GET, ORDERS_URI + "/" + orderId, null, token);
	}

	public EntityExchangeResult<String> pay(UUID orderId, String paymentToken, @Nullable String token) {
		return pay(orderId, paymentToken, UUID.randomUUID().toString(), token);
	}

	public EntityExchangeResult<String> pay(UUID orderId, String paymentToken, @Nullable String idempotencyKey,
			@Nullable String token) {
		RestTestClient.RequestBodySpec request = this.client.method(HttpMethod.POST)
			.uri(ORDERS_URI + "/" + orderId + "/payments");
		if (token != null) {
			request = request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
		}
		if (idempotencyKey != null) {
			request = request.header("Idempotency-Key", idempotencyKey);
		}
		return request.contentType(MediaType.APPLICATION_JSON)
			.body("{\"paymentToken\":\"" + paymentToken + "\"}")
			.exchange()
			.returnResult(String.class);
	}

	public EntityExchangeResult<String> payWithoutIdempotencyKey(UUID orderId, String paymentToken,
			@Nullable String token) {
		return pay(orderId, paymentToken, null, token);
	}

	public EntityExchangeResult<String> cancel(UUID orderId, @Nullable String token) {
		return exchange(HttpMethod.PUT, ORDERS_URI + "/" + orderId + "/status", "{\"status\":\"CANCELLED\"}", token);
	}

	public EntityExchangeResult<String> adminList(String query, @Nullable String token) {
		return exchange(HttpMethod.GET, withQuery(ADMIN_ORDERS_URI, query), null, token);
	}

	public EntityExchangeResult<String> adminGet(UUID orderId, @Nullable String token) {
		return exchange(HttpMethod.GET, ADMIN_ORDERS_URI + "/" + orderId, null, token);
	}

	public EntityExchangeResult<String> adminChangeStatus(UUID orderId, String status, @Nullable String token) {
		return exchange(HttpMethod.PUT, ADMIN_ORDERS_URI + "/" + orderId + "/status",
				"{\"status\":\"" + status + "\"}", token);
	}

	/** Cambio de estado administrativo con un cuerpo JSON arbitrario (nota, {@code expectedStatus}). */
	public EntityExchangeResult<String> adminUpdateStatus(UUID orderId, String body, @Nullable String token) {
		return exchange(HttpMethod.PUT, ADMIN_ORDERS_URI + "/" + orderId + "/status", body, token);
	}

	/** Despacha la orden ({@code PAID -> SHIPPED}) con transportista y guía obligatorios. */
	public EntityExchangeResult<String> adminShip(UUID orderId, String carrier, String trackingNumber,
			@Nullable String token) {
		return adminShip(orderId, carrier, trackingNumber, null, token);
	}

	/** Despacha la orden ({@code PAID -> SHIPPED}) con transportista, guía y nota opcional. */
	public EntityExchangeResult<String> adminShip(UUID orderId, String carrier, String trackingNumber,
			@Nullable String note, @Nullable String token) {
		String noteJson = note == null ? "" : ",\"note\":\"" + note + "\"";
		return adminUpdateStatus(orderId, "{\"status\":\"SHIPPED\",\"carrier\":\"" + carrier
				+ "\",\"trackingNumber\":\"" + trackingNumber + "\"" + noteJson + "}", token);
	}

	/** Cancelación administrativa con {@code expectedStatus} y nota. */
	public EntityExchangeResult<String> adminCancel(UUID orderId, String expectedStatus, String note,
			@Nullable String token) {
		return adminUpdateStatus(orderId,
				"{\"status\":\"CANCELLED\",\"expectedStatus\":\"" + expectedStatus + "\",\"note\":\"" + note + "\"}",
				token);
	}

	/** Corrección del despacho: {@code PUT /api/v1/admin/orders/{orderId}/shipment}. */
	public EntityExchangeResult<String> adminCorrectShipment(UUID orderId, String carrier, String trackingNumber,
			@Nullable String token) {
		return adminUpdateShipment(orderId,
				"{\"carrier\":\"" + carrier + "\",\"trackingNumber\":\"" + trackingNumber + "\"}", token);
	}

	/** Petición cruda de corrección de despacho (útil para validar 400). */
	public EntityExchangeResult<String> adminUpdateShipment(UUID orderId, String body, @Nullable String token) {
		return exchange(HttpMethod.PUT, ADMIN_ORDERS_URI + "/" + orderId + "/shipment", body, token);
	}

	/** Informe del panel de administración: {@code GET /api/v1/admin/reports/{name}?{query}} ({@code query} sin {@code ?}). */
	public EntityExchangeResult<String> report(String name, String query, @Nullable String token) {
		return exchange(HttpMethod.GET, withQuery(ADMIN_REPORTS_URI + "/" + name, query), null, token);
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

	/** Dirección de envío válida como JSON. */
	public static String validAddress() {
		return """
				{"recipient":"Ana Pérez","street":"Av. Siempre Viva 742","additionalInfo":"Depto 5",\
				"commune":"Providencia","region":"Metropolitana","phone":"+56911111111"}""";
	}

	public static JsonNode json(EntityExchangeResult<String> result) {
		String body = result.getResponseBody();
		return MAPPER.readTree(body == null ? "{}" : body);
	}

	private static String withQuery(String uri, String query) {
		return query.isEmpty() ? uri : uri + "?" + query;
	}

}
