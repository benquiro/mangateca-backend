package com.mangateca.api.order.support;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;

/** Llamadas HTTP y datos de prueba de las solicitudes de devolución (feature 034, US11). */
public final class ReturnTestSupport {

	public static final String ADMIN_URI = "/api/v1/admin/return-requests";

	private final OrderClient client;

	private final JdbcClient jdbc;

	public ReturnTestSupport(OrderClient client, JdbcClient jdbc) {
		this.client = client;
		this.jdbc = jdbc;
	}

	public static String createBody(String reason, @Nullable String comment, Map<UUID, Integer> quantities) {
		StringBuilder lines = new StringBuilder();
		quantities.forEach((lineId, quantity) -> {
			if (lines.length() > 0) {
				lines.append(',');
			}
			lines.append("{\"orderLineId\":\"").append(lineId).append("\",\"quantity\":").append(quantity).append('}');
		});
		String commentJson = comment == null ? "" : ",\"comment\":\"" + comment + "\"";
		return "{\"reason\":\"" + reason + "\"" + commentJson + ",\"lines\":[" + lines + "]}";
	}

	public EntityExchangeResult<String> create(UUID orderId, String body, @Nullable String token) {
		return this.client.exchange(org.springframework.http.HttpMethod.POST,
				OrderClient.ORDERS_URI + "/" + orderId + "/return-requests", body, token);
	}

	public EntityExchangeResult<String> adminList(String query, @Nullable String token) {
		return this.client.exchange(org.springframework.http.HttpMethod.GET,
				query.isEmpty() ? ADMIN_URI : ADMIN_URI + "?" + query, null, token);
	}

	public EntityExchangeResult<String> adminGet(UUID id, @Nullable String token) {
		return this.client.exchange(org.springframework.http.HttpMethod.GET, ADMIN_URI + "/" + id, null, token);
	}

	public EntityExchangeResult<String> decide(UUID id, String status, @Nullable String comment,
			@Nullable String token) {
		String body = "{\"status\":\"" + status + "\"" + (comment == null ? "" : ",\"comment\":\"" + comment + "\"")
				+ "}";
		return this.client.exchange(org.springframework.http.HttpMethod.PUT, ADMIN_URI + "/" + id + "/status", body,
				token);
	}

	public EntityExchangeResult<String> receipt(UUID id, @Nullable String token) {
		return this.client.exchange(org.springframework.http.HttpMethod.PUT, ADMIN_URI + "/" + id + "/receipt", null,
				token);
	}

	/** Ids de las líneas de la orden, en el orden de la orden. */
	public List<UUID> lineIds(UUID orderId) {
		return this.jdbc.sql("SELECT id FROM order_lines WHERE order_id = :orderId ORDER BY position")
			.param("orderId", orderId)
			.query(UUID.class)
			.list();
	}

	/** Inserta una solicitud ya en {@code status} sobre {@code orderId} y sus líneas ({@code orderLineId → cantidad}). */
	public UUID insert(UUID orderId, UUID customerId, String status, long refundAmount, Map<UUID, Integer> quantities,
			Instant createdAt) {
		UUID id = UUID.randomUUID();
		boolean decided = !status.equals("PENDING");
		this.jdbc.sql("""
				INSERT INTO return_requests (id, order_id, customer_id, reason, customer_comment, status, admin_comment,
				  refund_amount, refund_gateway_reference, refund_failure_count, created_at, decided_at, received_at,
				  refunded_at, updated_at)
				VALUES (:id, :orderId, :customerId, 'DAMAGED', NULL, :status, :adminComment, :amount, :reference,
				  :failures, :createdAt, :decidedAt, :receivedAt, :refundedAt, :createdAt)
				""")
			.param("id", id)
			.param("orderId", orderId)
			.param("customerId", customerId)
			.param("status", status)
			.param("adminComment", status.equals("REJECTED") ? "No aplica" : null, java.sql.Types.VARCHAR)
			.param("amount", refundAmount)
			.param("reference", status.equals("REFUNDED") ? "sim_" + id : null, java.sql.Types.VARCHAR)
			.param("failures", status.equals("REFUND_FAILED") ? 1 : 0)
			.param("createdAt", Timestamp.from(createdAt))
			.param("decidedAt", decided ? Timestamp.from(createdAt) : null, java.sql.Types.TIMESTAMP)
			.param("receivedAt",
					status.equals("REFUNDED") || status.equals("REFUND_FAILED") ? Timestamp.from(createdAt) : null,
					java.sql.Types.TIMESTAMP)
			.param("refundedAt", status.equals("REFUNDED") ? Timestamp.from(createdAt) : null,
					java.sql.Types.TIMESTAMP)
			.update();
		quantities.forEach((lineId, quantity) -> this.jdbc.sql("""
				INSERT INTO return_request_lines (return_request_id, order_line_id, quantity)
				VALUES (:id, :lineId, :quantity)
				""").param("id", id).param("lineId", lineId).param("quantity", quantity).update());
		return id;
	}

	public String status(UUID id) {
		return this.jdbc.sql("SELECT status FROM return_requests WHERE id = :id")
			.param("id", id)
			.query(String.class)
			.single();
	}

	public Map<String, Object> row(UUID id) {
		return this.jdbc.sql("SELECT * FROM return_requests WHERE id = :id").param("id", id).query().singleRow();
	}

	public long count(UUID orderId) {
		return this.jdbc.sql("SELECT count(*) FROM return_requests WHERE order_id = :orderId")
			.param("orderId", orderId)
			.query(Long.class)
			.single();
	}

	/** Movimientos {@code RETURN} del producto, con su orden. */
	public List<Map<String, Object>> returnMovements(UUID productId) {
		return this.jdbc.sql("SELECT * FROM stock_movements WHERE product_id = :productId AND reason = 'RETURN'")
			.param("productId", productId)
			.query()
			.listOfRows();
	}

	public boolean inStock(UUID productId) {
		return this.jdbc.sql("SELECT in_stock FROM product_metrics WHERE product_id = :productId")
			.param("productId", productId)
			.query(Boolean.class)
			.single();
	}

	public void clear() {
		this.jdbc.sql("DELETE FROM return_requests").update();
	}

}
