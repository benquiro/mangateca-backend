package com.mangateca.api.inventory.support;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Stock y movimientos de prueba insertados con JDBC, sin pasar por el servicio. Sin {@code clear()}: la cascada de
 * V5 vacía las tablas al borrar los productos con {@code CatalogTestData.clear()}.
 */
@Component
public class InventoryTestData {

	public static final UUID ADMIN_ID = UUID.fromString("00000000-0000-0000-0000-0000000000a1");

	public static final String ADMIN_EMAIL = "admin@example.com";

	private final JdbcClient jdbc;

	public InventoryTestData(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Crea o reemplaza la fila de stock del producto. */
	public void stock(UUID productId, int quantity, long version) {
		jdbc.sql("""
				INSERT INTO stock_levels (product_id, quantity, version, updated_at)
				VALUES (:productId, :quantity, :version, now())
				ON CONFLICT (product_id) DO UPDATE SET quantity = EXCLUDED.quantity, version = EXCLUDED.version
				""")
			.param("productId", productId)
			.param("quantity", quantity)
			.param("version", version)
			.update();
	}

	/** Inserta un movimiento del administrador fijo de pruebas. */
	public void movement(UUID productId, int delta, int quantityAfter, String reason, @Nullable String note,
			long stockVersion, Instant createdAt) {
		jdbc.sql("""
				INSERT INTO stock_movements (id, product_id, delta, quantity_after, reason, note, admin_id,
				  admin_email, stock_version, created_at)
				VALUES (:id, :productId, :delta, :quantityAfter, :reason, :note, :adminId, :adminEmail,
				  :stockVersion, :createdAt)
				""")
			.param("id", UUID.randomUUID())
			.param("productId", productId)
			.param("delta", delta)
			.param("quantityAfter", quantityAfter)
			.param("reason", reason)
			.param("note", note, java.sql.Types.VARCHAR)
			.param("adminId", ADMIN_ID)
			.param("adminEmail", ADMIN_EMAIL)
			.param("stockVersion", stockVersion)
			.param("createdAt", Timestamp.from(createdAt))
			.update();
	}

	public Optional<Map<String, Object>> findStock(UUID productId) {
		return jdbc.sql("SELECT * FROM stock_levels WHERE product_id = :productId")
			.param("productId", productId)
			.query()
			.listOfRows()
			.stream()
			.findFirst();
	}

	public long countMovements(UUID productId) {
		return jdbc.sql("SELECT count(*) FROM stock_movements WHERE product_id = :productId")
			.param("productId", productId)
			.query(Long.class)
			.single();
	}

	/** Versiones de stock de los movimientos del producto, en orden ascendente. */
	public List<Long> stockVersions(UUID productId) {
		return jdbc.sql("SELECT stock_version FROM stock_movements WHERE product_id = :productId ORDER BY stock_version")
			.param("productId", productId)
			.query(Long.class)
			.list();
	}

	/** Huella ({@code md5}) de stocks y movimientos: igual antes y después de una consulta de solo lectura (SC-005). */
	public String snapshotHash() {
		return jdbc.sql("""
				SELECT md5(concat_ws('|',
				  (SELECT coalesce(string_agg(t::text, ',' ORDER BY t.product_id), '') FROM stock_levels t),
				  (SELECT coalesce(string_agg(t::text, ',' ORDER BY t.id), '') FROM stock_movements t)))
				""").query(String.class).single();
	}

}
