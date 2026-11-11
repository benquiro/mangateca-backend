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

	private final JdbcClient jdbc;

	public OrderTestData(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Borra todas las órdenes; líneas, cambios de estado e intentos caen por la cascada de V7. Los reembolsos se borran
	 * antes porque referencian intentos de pago (V8).
	 */
	public void clear() {
		jdbc.sql("DELETE FROM refunds").update();
		jdbc.sql("DELETE FROM orders").update();
	}

	/**
	 * Inserta una orden en {@code status} con una línea por producto (en el orden del mapa), su historial coherente
	 * ({@code CANCELLED} con motivo {@code CUSTOMER}; {@code PAID}, {@code SHIPPED} y {@code DELIVERED} con un intento
	 * {@code APPROVED}) y devuelve su ID.
	 */
	public UUID order(UUID customerId, String email, OrderStatus status, Instant createdAt,
			Map<UUID, Integer> quantities, Map<UUID, Long> unitPrices) {
		UUID id = UUID.randomUUID();
		long total = 0;
		int totalQuantity = 0;
		for (Map.Entry<UUID, Integer> entry : quantities.entrySet()) {
			total += unitPrices.get(entry.getKey()) * entry.getValue();
			totalQuantity += entry.getValue();
		}
		String reason = status == OrderStatus.CANCELLED ? "CUSTOMER" : null;
		jdbc.sql("""
				INSERT INTO orders (id, customer_id, customer_email, status, cancellation_reason, total, total_quantity,
				  ship_recipient, ship_street, ship_additional_info, ship_commune, ship_region, ship_phone, created_at,
				  payment_deadline, updated_at)
				VALUES (:id, :customerId, :email, :status, :reason, :total, :totalQuantity, 'Ana Pérez',
				  'Av. Siempre Viva 742', NULL, 'Providencia', 'Metropolitana', '+56911111111', :createdAt, :deadline,
				  :createdAt)
				""")
			.param("id", id)
			.param("customerId", customerId)
			.param("email", email)
			.param("status", status.name())
			.param("reason", reason, Types.VARCHAR)
			.param("total", total)
			.param("totalQuantity", totalQuantity)
			.param("createdAt", Timestamp.from(createdAt))
			.param("deadline", Timestamp.from(createdAt.plus(Duration.ofMinutes(30))))
			.update();
		int position = 1;
		for (Map.Entry<UUID, Integer> entry : quantities.entrySet()) {
			long unitPrice = unitPrices.get(entry.getKey());
			jdbc.sql("""
					INSERT INTO order_lines (id, order_id, position, product_id, title, unit_price, quantity, subtotal)
					VALUES (:id, :orderId, :position, :productId, :title, :unitPrice, :quantity, :subtotal)
					""")
				.param("id", UUID.randomUUID())
				.param("orderId", id)
				.param("position", position)
				.param("productId", entry.getKey())
				.param("title", "Producto " + position)
				.param("unitPrice", unitPrice)
				.param("quantity", entry.getValue())
				.param("subtotal", unitPrice * entry.getValue())
				.update();
			position++;
		}
		List<OrderStatus> path = switch (status) {
			case PENDING_PAYMENT -> List.of(OrderStatus.PENDING_PAYMENT);
			case PAID -> List.of(OrderStatus.PENDING_PAYMENT, OrderStatus.PAID);
			case SHIPPED -> List.of(OrderStatus.PENDING_PAYMENT, OrderStatus.PAID, OrderStatus.SHIPPED);
			case DELIVERED ->
				List.of(OrderStatus.PENDING_PAYMENT, OrderStatus.PAID, OrderStatus.SHIPPED, OrderStatus.DELIVERED);
			case CANCELLED -> List.of(OrderStatus.PENDING_PAYMENT, OrderStatus.CANCELLED);
		};
		for (int sequence = 1; sequence <= path.size(); sequence++) {
			OrderStatus step = path.get(sequence - 1);
			jdbc.sql("""
					INSERT INTO order_status_changes (id, order_id, sequence, status, cancellation_reason, changed_at)
					VALUES (:id, :orderId, :sequence, :status, :reason, :changedAt)
					""")
				.param("id", UUID.randomUUID())
				.param("orderId", id)
				.param("sequence", sequence)
				.param("status", step.name())
				.param("reason", step == OrderStatus.CANCELLED ? "CUSTOMER" : null, Types.VARCHAR)
				.param("changedAt", Timestamp.from(createdAt))
				.update();
		}
		if (path.contains(OrderStatus.PAID)) {
			jdbc.sql("""
					INSERT INTO payment_attempts (id, order_id, result, amount, gateway_reference, attempted_at)
					VALUES (:id, :orderId, 'APPROVED', :amount, :reference, :attemptedAt)
					""")
				.param("id", UUID.randomUUID())
				.param("orderId", id)
				.param("amount", total)
				.param("reference", "test-" + id)
				.param("attemptedAt", Timestamp.from(createdAt))
				.update();
		}
		return id;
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
