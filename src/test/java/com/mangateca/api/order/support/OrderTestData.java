package com.mangateca.api.order.support;

import com.mangateca.api.order.domain.OrderStatus;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Órdenes de prueba insertadas con JDBC, sin pasar por el servicio y <strong>sin tocar el stock</strong>. Por eso: sus
 * productos MUST tener fila en {@code stock_levels} (cancelarlas o expirarlas libera stock) y no se usan donde se
 * afirma la invariante SC-002 ni el stock resultante; esos escenarios crean la orden por HTTP.
 */
@Component
public class OrderTestData {

	private static final UUID REPORT_ADMIN_ID = UUID.fromString("00000000-0000-0000-0000-0000000000a1");

	private final JdbcClient jdbc;

	public OrderTestData(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Borra todas las órdenes; líneas, cambios de estado e intentos caen por la cascada de V7. Los reembolsos se borran
	 * antes porque referencian intentos de pago (V8); las devoluciones, porque referencian órdenes y líneas (V32).
	 */
	public void clear() {
		jdbc.sql("DELETE FROM payment_notifications").update();
		jdbc.sql("DELETE FROM payment_idempotency_keys").update();
		jdbc.sql("DELETE FROM refunds").update();
		jdbc.sql("DELETE FROM return_requests").update();
		jdbc.sql("DELETE FROM orders").update();
	}

	/**
	 * Inserta una orden en {@code status} con una línea por producto (en el orden del mapa), su historial coherente
	 * ({@code CANCELLED} con motivo {@code CUSTOMER}; {@code PAID}, {@code SHIPPED} y {@code DELIVERED} con un intento
	 * {@code APPROVED}) y devuelve su ID. Todos los cambios de estado quedan en {@code createdAt}.
	 */
	public UUID order(UUID customerId, String email, OrderStatus status, Instant createdAt,
			Map<UUID, Integer> quantities, Map<UUID, Long> unitPrices) {
		return insert(customerId, email, status, false, createdAt, createdAt, Duration.ZERO, quantities, unitPrices,
				null, 0L);
	}

	/**
	 * Como {@link #order(UUID, String, OrderStatus, Instant, Map, Map)} pero congelando explícitamente {@code shippingCost}
	 * (feature 029); {@code total = Σ productos + shippingCost}.
	 */
	public UUID order(UUID customerId, String email, OrderStatus status, Instant createdAt,
			Map<UUID, Integer> quantities, Map<UUID, Long> unitPrices, long shippingCost) {
		return insert(customerId, email, status, false, createdAt, createdAt, Duration.ZERO, quantities, unitPrices,
				null, shippingCost);
	}

	/**
	 * Como {@link #order(UUID, String, OrderStatus, Instant, Map, Map)} pero con instante de pago propio y títulos
	 * congelados por producto: la fila {@code PAID} del historial y el intento {@code APPROVED} quedan en {@code paidAt};
	 * {@code SHIPPED} en {@code paidAt + 1 día} y {@code DELIVERED} en {@code paidAt + 2 días}. Un producto sin título
	 * en {@code titles} usa {@code "Producto " + posición}.
	 */
	public UUID order(UUID customerId, String email, OrderStatus status, Instant createdAt, Instant paidAt,
			Map<UUID, Integer> quantities, Map<UUID, Long> unitPrices, Map<UUID, String> titles) {
		return insert(customerId, email, status, false, createdAt, paidAt, Duration.ofDays(1), quantities, unitPrices,
				titles, 0L);
	}

	/** Igual que la sobrecarga con {@code paidAt} y {@code titles}, fijando un {@code shippingCost} explícito. */
	public UUID order(UUID customerId, String email, OrderStatus status, Instant createdAt, Instant paidAt,
			Map<UUID, Integer> quantities, Map<UUID, Long> unitPrices, Map<UUID, String> titles, long shippingCost) {
		return insert(customerId, email, status, false, createdAt, paidAt, Duration.ofDays(1), quantities, unitPrices,
				titles, shippingCost);
	}

	/**
	 * Orden pagada y luego cancelada por un administrador con reembolso, coherente con {@code Order.cancelByAdmin}:
	 * {@code CANCELLED} con motivo {@code ADMIN}, historial {@code PENDING_PAYMENT → PAID (paidAt) → CANCELLED (paidAt
	 * + 1 día)}, intento {@code APPROVED} y su fila en {@code refunds} por el total.
	 */
	public UUID refundedOrder(UUID customerId, String email, Instant createdAt, Instant paidAt,
			Map<UUID, Integer> quantities, Map<UUID, Long> unitPrices) {
		return insert(customerId, email, OrderStatus.CANCELLED, true, createdAt, paidAt, Duration.ofDays(1), quantities,
				unitPrices, null, 0L);
	}

	private record Step(OrderStatus status, Instant at, @Nullable String reason) {
	}

	private UUID insert(UUID customerId, String email, OrderStatus status, boolean refunded, Instant createdAt,
			Instant paidAt, Duration step, Map<UUID, Integer> quantities, Map<UUID, Long> unitPrices,
			@Nullable Map<UUID, String> titles, long shippingCost) {
		UUID id = UUID.randomUUID();
		long productsSubtotal = 0;
		int totalQuantity = 0;
		for (Map.Entry<UUID, Integer> entry : quantities.entrySet()) {
			productsSubtotal += unitPrices.get(entry.getKey()) * entry.getValue();
			totalQuantity += entry.getValue();
		}
		long total = productsSubtotal + shippingCost;
		String reason = status == OrderStatus.CANCELLED ? (refunded ? "ADMIN" : "CUSTOMER") : null;
		jdbc.sql("""
				INSERT INTO orders (id, customer_id, customer_email, status, cancellation_reason, shipping_cost, total,
				  total_quantity, ship_recipient, ship_street, ship_additional_info, ship_commune, ship_region, ship_phone,
				  created_at, payment_deadline, updated_at)
				VALUES (:id, :customerId, :email, :status, :reason, :shippingCost, :total, :totalQuantity, 'Ana Pérez',
				  'Av. Siempre Viva 742', NULL, 'Providencia', 'Metropolitana', '+56911111111', :createdAt, :deadline,
				  :createdAt)
				""")
			.param("id", id)
			.param("customerId", customerId)
			.param("email", email)
			.param("status", status.name())
			.param("reason", reason, Types.VARCHAR)
			.param("shippingCost", shippingCost)
			.param("total", total)
			.param("totalQuantity", totalQuantity)
			.param("createdAt", Timestamp.from(createdAt))
			.param("deadline", Timestamp.from(createdAt.plus(Duration.ofMinutes(30))))
			.update();
		int position = 1;
		for (Map.Entry<UUID, Integer> entry : quantities.entrySet()) {
			long unitPrice = unitPrices.get(entry.getKey());
			String title = titles != null && titles.containsKey(entry.getKey()) ? titles.get(entry.getKey())
					: "Producto " + position;
			jdbc.sql("""
					INSERT INTO order_lines (id, order_id, position, product_id, title, unit_price, quantity, subtotal)
					VALUES (:id, :orderId, :position, :productId, :title, :unitPrice, :quantity, :subtotal)
					""")
				.param("id", UUID.randomUUID())
				.param("orderId", id)
				.param("position", position)
				.param("productId", entry.getKey())
				.param("title", title)
				.param("unitPrice", unitPrice)
				.param("quantity", entry.getValue())
				.param("subtotal", unitPrice * entry.getValue())
				.update();
			position++;
		}
		Step pending = new Step(OrderStatus.PENDING_PAYMENT, createdAt, null);
		Step paid = new Step(OrderStatus.PAID, paidAt, null);
		List<Step> path;
		if (refunded) {
			path = List.of(pending, paid, new Step(OrderStatus.CANCELLED, paidAt.plus(step), "ADMIN"));
		}
		else {
			path = switch (status) {
				case PENDING_PAYMENT -> List.of(pending);
				case PAID -> List.of(pending, paid);
				case SHIPPED -> List.of(pending, paid, new Step(OrderStatus.SHIPPED, paidAt.plus(step), null));
				case DELIVERED -> List.of(pending, paid, new Step(OrderStatus.SHIPPED, paidAt.plus(step), null),
						new Step(OrderStatus.DELIVERED, paidAt.plus(step).plus(step), null));
				case CANCELLED -> List.of(pending, new Step(OrderStatus.CANCELLED, createdAt, "CUSTOMER"));
			};
		}
		for (int sequence = 1; sequence <= path.size(); sequence++) {
			Step entry = path.get(sequence - 1);
			boolean byAdmin = refunded && entry.status() == OrderStatus.CANCELLED;
			jdbc.sql("""
					INSERT INTO order_status_changes (id, order_id, sequence, status, cancellation_reason, changed_at,
					  admin_id, admin_email)
					VALUES (:id, :orderId, :sequence, :status, :reason, :changedAt, :adminId, :adminEmail)
					""")
				.param("id", UUID.randomUUID())
				.param("orderId", id)
				.param("sequence", sequence)
				.param("status", entry.status().name())
				.param("reason", entry.reason(), Types.VARCHAR)
				.param("changedAt", Timestamp.from(entry.at()))
				.param("adminId", byAdmin ? REPORT_ADMIN_ID : null, Types.OTHER)
				.param("adminEmail", byAdmin ? "admin@example.com" : null, Types.VARCHAR)
				.update();
		}
		if (path.stream().anyMatch(s -> s.status() == OrderStatus.PAID)) {
			UUID attemptId = UUID.randomUUID();
			jdbc.sql("""
					INSERT INTO payment_attempts
					  (id, order_id, result, amount, gateway_reference, attempted_at, resolved_at)
					VALUES (:id, :orderId, 'APPROVED', :amount, :reference, :attemptedAt, :resolvedAt)
					""")
				.param("id", attemptId)
				.param("orderId", id)
				.param("amount", total)
				.param("reference", "test-" + id)
				.param("attemptedAt", Timestamp.from(paidAt))
				.param("resolvedAt", Timestamp.from(paidAt))
				.update();
			if (refunded) {
				jdbc.sql("""
						INSERT INTO refunds
						  (id, order_id, payment_attempt_id, amount, gateway_reference, reason, refunded_at)
						VALUES (:id, :orderId, :attemptId, :amount, :reference, 'ADMIN_CANCELLATION', :refundedAt)
						""")
					.param("id", UUID.randomUUID())
					.param("orderId", id)
					.param("attemptId", attemptId)
					.param("amount", total)
					.param("reference", "refund-" + id)
					.param("refundedAt", Timestamp.from(paidAt.plus(step)))
					.update();
			}
		}
		return id;
	}

	/**
	 * Huella ({@code md5}) del contenido de órdenes, líneas, historial, intentos de pago y reembolsos, ordenado por
	 * {@code id}: dos huellas iguales indican que una consulta de solo lectura no cambió nada (SC-005).
	 */
	public String snapshotHash() {
		return jdbc.sql("""
				SELECT md5(concat_ws('|',
				  (SELECT coalesce(string_agg(t::text, ',' ORDER BY t.id), '') FROM orders t),
				  (SELECT coalesce(string_agg(t::text, ',' ORDER BY t.id), '') FROM order_lines t),
				  (SELECT coalesce(string_agg(t::text, ',' ORDER BY t.id), '') FROM order_status_changes t),
				  (SELECT coalesce(string_agg(t::text, ',' ORDER BY t.id), '') FROM payment_attempts t),
				  (SELECT coalesce(string_agg(t::text, ',' ORDER BY t.id), '') FROM refunds t)))
				""").query(String.class).single();
	}

	public String status(UUID orderId) {
		return jdbc.sql("SELECT status FROM orders WHERE id = :id").param("id", orderId).query(String.class).single();
	}

	public @Nullable String cancellationReason(UUID orderId) {
		return jdbc.sql("SELECT cancellation_reason FROM orders WHERE id = :id")
			.param("id", orderId)
			.query((rs, row) -> Optional.ofNullable(rs.getString(1)))
			.single()
			.orElse(null);
	}

	/** Intentos de pago de la orden, del más antiguo al más reciente. */
	public List<Map<String, Object>> attempts(UUID orderId) {
		return jdbc.sql("SELECT * FROM payment_attempts WHERE order_id = :id ORDER BY attempted_at")
			.param("id", orderId)
			.query()
			.listOfRows();
	}

	/** Reembolsos de la orden (como máximo uno). */
	public List<Map<String, Object>> refunds(UUID orderId) {
		return jdbc.sql("SELECT * FROM refunds WHERE order_id = :id").param("id", orderId).query().listOfRows();
	}

	/** Notificaciones recibidas para un pago de pasarela, por orden de recepción. */
	public List<Map<String, Object>> notifications(String gatewayPaymentId) {
		return jdbc.sql("""
				SELECT * FROM payment_notifications WHERE gateway_payment_id = :paymentId ORDER BY received_at
				""").param("paymentId", gatewayPaymentId).query().listOfRows();
	}

	/** Historial de estados de la orden con {@code admin_id}, {@code admin_email} y {@code note}, por secuencia. */
	public List<Map<String, Object>> statusChanges(UUID orderId) {
		return jdbc.sql("SELECT * FROM order_status_changes WHERE order_id = :id ORDER BY sequence")
			.param("id", orderId)
			.query()
			.listOfRows();
	}

	public long countOrders() {
		return jdbc.sql("SELECT count(*) FROM orders").query(Long.class).single();
	}

	/** Movimientos de stock del producto con el motivo dado, por versión de stock. */
	public List<Map<String, Object>> movements(UUID productId, String reason) {
		return jdbc.sql("""
				SELECT * FROM stock_movements WHERE product_id = :productId AND reason = :reason
				ORDER BY stock_version
				""").param("productId", productId).param("reason", reason).query().listOfRows();
	}

}
