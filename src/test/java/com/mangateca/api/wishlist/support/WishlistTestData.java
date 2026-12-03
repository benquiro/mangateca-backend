package com.mangateca.api.wishlist.support;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.awaitility.Awaitility;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Datos de prueba de la lista de deseos y los avisos: cuentas, elementos y avisos insertados por SQL directo,
 * consultas para verificar el estado persistido y espera de las publicaciones de {@code StockReplenished}.
 */
@Component
public class WishlistTestData {

	private static final Instant ACCOUNT_CREATED_AT = Instant.parse("2026-11-01T00:00:00Z");

	private final JdbcClient jdbc;

	private final List<UUID> createdUsers = new ArrayList<>();

	public WishlistTestData(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Borra los avisos, sus preferencias y registros de correo, los elementos y las cuentas creadas por este soporte. */
	public void clear() {
		jdbc.sql("DELETE FROM restock_email_log").update();
		jdbc.sql("DELETE FROM restock_email_preferences").update();
		jdbc.sql("DELETE FROM restock_alerts").update();
		jdbc.sql("DELETE FROM wishlist_items").update();
		for (UUID userId : createdUsers) {
			jdbc.sql("DELETE FROM users WHERE id = :id").param("id", userId).update();
		}
		createdUsers.clear();
	}

	/** Cliente con un correo único derivado del indicado. */
	public UUID customer(String email) {
		return user(email, "CUSTOMER");
	}

	public UUID admin(String email) {
		return user(email, "ADMIN");
	}

	public void item(UUID customerId, UUID productId, Instant addedAt) {
		jdbc.sql("INSERT INTO wishlist_items (customer_id, product_id, added_at) VALUES (:c, :p, :at)")
			.param("c", customerId)
			.param("p", productId)
			.param("at", Timestamp.from(addedAt))
			.update();
	}

	/** Inserta {@code count} elementos con productos aleatorios (sin fila en {@code products}: no hay FK). */
	public void fill(UUID customerId, int count) {
		jdbc.sql("""
				INSERT INTO wishlist_items (customer_id, product_id, added_at)
				SELECT :c, gen_random_uuid(), now() FROM generate_series(1, :count)""")
			.param("c", customerId)
			.param("count", count)
			.update();
	}

	public UUID alert(UUID customerId, UUID productId, long stockVersion, Instant createdAt, boolean read) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO restock_alerts (id, customer_id, product_id, stock_version, created_at, read)
				VALUES (:id, :c, :p, :v, :at, :read)""")
			.param("id", id)
			.param("c", customerId)
			.param("p", productId)
			.param("v", stockVersion)
			.param("at", Timestamp.from(createdAt))
			.param("read", read)
			.update();
		return id;
	}

	public long countItems(UUID customerId) {
		return jdbc.sql("SELECT count(*) FROM wishlist_items WHERE customer_id = :c")
			.param("c", customerId)
			.query(Long.class)
			.single();
	}

	public Map<String, Object> item(UUID customerId, UUID productId) {
		return jdbc.sql("SELECT * FROM wishlist_items WHERE customer_id = :c AND product_id = :p")
			.param("c", customerId)
			.param("p", productId)
			.query()
			.singleRow();
	}

	public List<Map<String, Object>> alerts(UUID customerId) {
		return jdbc.sql("SELECT * FROM restock_alerts WHERE customer_id = :c ORDER BY created_at, stock_version, id")
			.param("c", customerId)
			.query()
			.listOfRows();
	}

	public long countUnread(UUID customerId) {
		return jdbc.sql("SELECT count(*) FROM restock_alerts WHERE customer_id = :c AND NOT read")
			.param("c", customerId)
			.query(Long.class)
			.single();
	}

	/** Marca la cuenta como bloqueada, con la misma columna que usa la administración de usuarios (010). */
	public void block(UUID userId) {
		jdbc.sql("UPDATE users SET enabled = false WHERE id = :id").param("id", userId).update();
	}

	public String email(UUID userId) {
		return jdbc.sql("SELECT email FROM users WHERE id = :id").param("id", userId).query(String.class).single();
	}

	/**
	 * Espera, hasta 30 s, a que no quede ninguna publicación de {@code StockReplenished} sin completar desde
	 * {@code since}. Mira solo esas publicaciones: la tabla se comparte entre tests y puede tener otras sin completar a
	 * propósito.
	 */
	public void awaitReplenishmentsCompleted(Instant since) {
		Awaitility.await()
			.pollDelay(Duration.ZERO)
			.atMost(Duration.ofSeconds(30))
			.pollInterval(Duration.ofMillis(50))
			.untilAsserted(() -> {
				long pending = jdbc.sql("""
						SELECT count(*) FROM event_publication
						WHERE event_type LIKE '%StockReplenished'
						  AND publication_date >= :since AND completion_date IS NULL""")
					.param("since", Timestamp.from(since))
					.query(Long.class)
					.single();
				if (pending != 0) {
					throw new AssertionError("Quedan " + pending + " publicaciones de StockReplenished sin completar");
				}
			});
	}

	/** Borra las publicaciones de {@code StockReplenished} desde {@code since} (las que un test dejó sin completar). */
	public void deleteReplenishmentPublications(Instant since) {
		jdbc.sql("DELETE FROM event_publication WHERE event_type LIKE '%StockReplenished' AND publication_date >= :since")
			.param("since", Timestamp.from(since))
			.update();
	}

	private UUID user(String email, String role) {
		UUID id = UUID.randomUUID();
		String unique = email.toLowerCase(Locale.ROOT).replace("@", "." + id.toString().substring(0, 8) + "@");
		Timestamp now = Timestamp.from(ACCOUNT_CREATED_AT);
		jdbc.sql("""
				INSERT INTO users (id, email, display_name, password_hash, role, created_at, updated_at)
				VALUES (:id, :email, :name, 'x', :role, :now, :now)""")
			.param("id", id)
			.param("email", unique)
			.param("name", "Cuenta de prueba")
			.param("role", role)
			.param("now", now)
			.update();
		createdUsers.add(id);
		return id;
	}

}
