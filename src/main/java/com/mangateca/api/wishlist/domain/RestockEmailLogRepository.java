package com.mangateca.api.wishlist.domain;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Registro del último correo de reposición por cliente y producto (feature 012, FR-029). Sin entidad: solo lo escribe
 * la sentencia atómica de {@link #claim}, que respeta el límite de 24 h incluso con reposiciones concurrentes.
 */
@Repository
public class RestockEmailLogRepository {

	private final JdbcClient jdbc;

	public RestockEmailLogRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Reclama el correo de {@code productId} para cada cliente de {@code customerIds} que no haya recibido otro en las
	 * últimas 24 h, y devuelve solo esos clientes. El intento cuenta aunque el SMTP falle después (research R13).
	 * Colección vacía no consulta.
	 */
	public List<UUID> claim(UUID productId, Collection<UUID> customerIds, Instant now) {
		if (customerIds.isEmpty()) {
			return List.of();
		}
		return this.jdbc.sql("""
				INSERT INTO restock_email_log (customer_id, product_id, last_sent_at)
				SELECT w.customer_id, w.product_id, CAST(:now AS timestamptz) FROM wishlist_items w
				WHERE w.product_id = :productId AND w.customer_id IN (:customerIds)
				ON CONFLICT (customer_id, product_id) DO UPDATE SET last_sent_at = CAST(:now AS timestamptz)
				WHERE restock_email_log.last_sent_at <= CAST(:now AS timestamptz) - interval '24 hours'
				RETURNING customer_id""")
			.param("now", Timestamp.from(now))
			.param("productId", productId)
			.param("customerIds", customerIds)
			.query(UUID.class)
			.list();
	}

}
