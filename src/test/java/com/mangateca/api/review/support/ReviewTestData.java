package com.mangateca.api.review.support;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Datos de prueba de reseñas: cuentas (clientes y administradores) y reseñas insertadas por SQL directo, y consultas
 * de la tabla {@code reviews} para verificar el estado persistido.
 */
@Component
public class ReviewTestData {

	private final JdbcClient jdbc;

	private final List<UUID> createdUsers = new ArrayList<>();

	public ReviewTestData(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Borra todas las reseñas y las cuentas creadas por este soporte. */
	public void clear() {
		jdbc.sql("DELETE FROM reviews").update();
		for (UUID userId : createdUsers) {
			jdbc.sql("DELETE FROM users WHERE id = :id").param("id", userId).update();
		}
		createdUsers.clear();
	}

	/** Cliente con el nombre visible dado y un correo único derivado de él. */
	public UUID customer(String displayName) {
		return user(displayName, "CUSTOMER");
	}

	public UUID admin(String displayName) {
		return user(displayName, "ADMIN");
	}

	/** Correo del usuario, para armar los tokens de prueba. */
	public String email(UUID userId) {
		return jdbc.sql("SELECT email FROM users WHERE id = :id").param("id", userId).query(String.class).single();
	}

	public void rename(UUID userId, String displayName) {
		jdbc.sql("UPDATE users SET display_name = :name WHERE id = :id")
			.param("name", displayName)
			.param("id", userId)
			.update();
	}

	/** Reseña {@code VISIBLE}. */
	public UUID review(UUID productId, UUID authorId, int rating, @Nullable String comment, Instant createdAt) {
		return insert(productId, authorId, rating, comment, createdAt, null, null, null, null);
	}

	/** Reseña {@code VISIBLE} editada en {@code editedAt}. */
	public UUID editedReview(UUID productId, UUID authorId, int rating, @Nullable String comment, Instant createdAt,
			Instant editedAt) {
		return insert(productId, authorId, rating, comment, createdAt, editedAt, null, null, null);
	}

	/** Reseña {@code HIDDEN} con motivo, administrador y fecha de ocultación. */
	public UUID hiddenReview(UUID productId, UUID authorId, int rating, @Nullable String comment, Instant createdAt,
			String reason, UUID adminId, Instant hiddenAt) {
		return insert(productId, authorId, rating, comment, createdAt, null, reason, adminId, hiddenAt);
	}

	public Map<String, Object> row(UUID reviewId) {
		return jdbc.sql("SELECT * FROM reviews WHERE id = :id").param("id", reviewId).query().singleRow();
	}

	public void delete(UUID reviewId) {
		jdbc.sql("DELETE FROM reviews WHERE id = :id").param("id", reviewId).update();
	}

	public boolean exists(UUID reviewId) {
		return jdbc.sql("SELECT count(*) FROM reviews WHERE id = :id")
			.param("id", reviewId)
			.query(Long.class)
			.single() > 0;
	}

	public long count() {
		return jdbc.sql("SELECT count(*) FROM reviews").query(Long.class).single();
	}

	private UUID user(String displayName, String role) {
		UUID id = UUID.randomUUID();
		String email = displayName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", ".") + "."
				+ id.toString().substring(0, 8) + "@example.com";
		Timestamp now = Timestamp.from(Instant.parse("2026-11-01T00:00:00Z"));
		jdbc.sql("""
				INSERT INTO users (id, email, display_name, password_hash, role, created_at, updated_at)
				VALUES (:id, :email, :name, 'x', :role, :now, :now)""")
			.param("id", id)
			.param("email", email)
			.param("name", displayName)
			.param("role", role)
			.param("now", now)
			.update();
		createdUsers.add(id);
		return id;
	}

	private UUID insert(UUID productId, UUID authorId, int rating, @Nullable String comment, Instant createdAt,
			@Nullable Instant editedAt, @Nullable String reason, @Nullable UUID adminId, @Nullable Instant hiddenAt) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO reviews (id, product_id, author_id, rating, comment, status, created_at, edited_at,
				                     hidden_reason, hidden_by, hidden_at)
				VALUES (:id, :productId, :authorId, :rating, :comment, :status, :createdAt, :editedAt,
				        :reason, :adminId, :hiddenAt)""")
			.param("id", id)
			.param("productId", productId)
			.param("authorId", authorId)
			.param("rating", rating)
			.param("comment", comment)
			.param("status", reason == null ? "VISIBLE" : "HIDDEN")
			.param("createdAt", Timestamp.from(createdAt))
			.param("editedAt", editedAt == null ? null : Timestamp.from(editedAt))
			.param("reason", reason)
			.param("adminId", adminId)
			.param("hiddenAt", hiddenAt == null ? null : Timestamp.from(hiddenAt))
			.update();
		return id;
	}

}
