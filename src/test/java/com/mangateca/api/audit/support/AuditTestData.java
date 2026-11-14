package com.mangateca.api.audit.support;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Entradas de auditoría insertadas con JDBC, sin pasar por los servicios productores. La base se comparte entre
 * IT: cada test usa actores y recursos aleatorios propios y filtra por ellos.
 */
public final class AuditTestData {

	private final JdbcClient jdbc;

	public AuditTestData(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public void insert(String type, UUID actorId, String actorEmail, String resourceType, UUID resourceId,
			@Nullable String previous, String current, @Nullable String reason, @Nullable String note,
			@Nullable String refundReference, Instant occurredAt) {
		this.jdbc.sql("""
				INSERT INTO admin_audit_entries (id, change_type, actor_id, actor_email, resource_type, resource_id,
				  previous_value, new_value, reason, note, refund_reference, occurred_at)
				VALUES (:id, :type, :actorId, :actorEmail, :resourceType, :resourceId, :previous, :current, :reason,
				  :note, :refundReference, :occurredAt)
				""")
			.param("id", UUID.randomUUID())
			.param("type", type)
			.param("actorId", actorId)
			.param("actorEmail", actorEmail)
			.param("resourceType", resourceType)
			.param("resourceId", resourceId)
			.param("previous", previous, java.sql.Types.VARCHAR)
			.param("current", current)
			.param("reason", reason, java.sql.Types.VARCHAR)
			.param("note", note, java.sql.Types.VARCHAR)
			.param("refundReference", refundReference, java.sql.Types.VARCHAR)
			.param("occurredAt", Timestamp.from(occurredAt))
			.update();
	}

	/**
	 * Inserta {@code n} entradas {@code PRODUCT_PRICE} con {@code generate_series}, una por segundo hacia atrás desde
	 * ahora, todas del mismo actor y recurso.
	 */
	public void insertMany(int n, UUID actorId, UUID resourceId) {
		this.jdbc.sql("""
				INSERT INTO admin_audit_entries (id, change_type, actor_id, actor_email, resource_type, resource_id,
				  previous_value, new_value, occurred_at)
				SELECT gen_random_uuid(), 'PRODUCT_PRICE', :actorId, 'bulk@mangateca.com', 'PRODUCT', :resourceId,
				  (g * 10)::text || ' CLP', (g * 10 + 5)::text || ' CLP', now() - (g || ' seconds')::interval
				FROM generate_series(1, :n) AS g
				""")
			.param("actorId", actorId)
			.param("resourceId", resourceId)
			.param("n", n)
			.update();
	}

	/** Borra las entradas de un actor propio del test (solo desde tests; la aplicación nunca borra). */
	public void deleteByActor(UUID actorId) {
		this.jdbc.sql("DELETE FROM admin_audit_entries WHERE actor_id = :actorId").param("actorId", actorId).update();
	}

}
