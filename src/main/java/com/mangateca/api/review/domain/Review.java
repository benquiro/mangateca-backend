package com.mangateca.api.review.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Persistable;

/**
 * Reseña de compra verificada de un producto (data-model). Las invariantes (calificación, título, comentario, motivo de
 * ocultación y transiciones) viven aquí; el estado del producto y la propiedad se comprueban en la aplicación. Una
 * transición no permitida lanza {@link ReviewTransitionException} antes de modificar ningún campo.
 */
@Entity
@Table(name = "reviews")
@Getter
public class Review implements Persistable<UUID> {

	public static final int MIN_RATING = 1;

	public static final int MAX_RATING = 5;

	public static final int MAX_TITLE_LENGTH = 100;

	public static final int MAX_COMMENT_LENGTH = 2000;

	public static final int MAX_REASON_LENGTH = 500;

	@Id
	private UUID id;

	@Column(name = "product_id", nullable = false)
	private UUID productId;

	@Column(name = "author_id", nullable = false)
	private UUID authorId;

	@JdbcTypeCode(SqlTypes.SMALLINT)
	@Column(nullable = false)
	private int rating;

	@Column(length = MAX_TITLE_LENGTH)
	private @Nullable String title;

	@Column(length = MAX_COMMENT_LENGTH)
	private @Nullable String comment;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private ReviewStatus status;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "edited_at")
	private @Nullable Instant editedAt;

	@Column(name = "hidden_reason", length = MAX_REASON_LENGTH)
	private @Nullable String hiddenReason;

	@Column(name = "hidden_by")
	private @Nullable UUID hiddenBy;

	@Column(name = "hidden_at")
	private @Nullable Instant hiddenAt;

	/** Verdadero hasta que se inserta o se carga: evita el {@code SELECT} previo de {@code merge} con id asignado. */
	@Transient
	@Getter(AccessLevel.NONE)
	private boolean newReview = true;

	protected Review() {
		// JPA
	}

	private Review(UUID productId, UUID authorId, int rating, @Nullable String title, @Nullable String comment,
			Instant now) {
		this.id = UUID.randomUUID();
		this.productId = productId;
		this.authorId = authorId;
		this.rating = rating;
		this.title = title;
		this.comment = comment;
		this.status = ReviewStatus.VISIBLE;
		this.createdAt = now;
	}

	/**
	 * Reseña nueva {@code VISIBLE}. Calificación fuera de 1..5, título de más de 100 caracteres o comentario de más de
	 * 2000 caracteres tras recortarlos → {@link IllegalArgumentException}; en blanco se guardan como {@code null}.
	 */
	public static Review create(UUID productId, UUID authorId, int rating, @Nullable String title,
			@Nullable String comment, Instant now) {
		return new Review(productId, authorId, validRating(rating), normalizedTitle(title), normalizedComment(comment),
				now);
	}

	public static Review create(UUID productId, UUID authorId, int rating, @Nullable String comment, Instant now) {
		return create(productId, authorId, rating, null, comment, now);
	}

	/** Reemplaza calificación, título y comentario. Solo {@code VISIBLE}; si no, {@link ReviewTransitionException}. */
	public void edit(int rating, @Nullable String title, @Nullable String comment, Instant now) {
		if (status != ReviewStatus.VISIBLE) {
			throw new ReviewTransitionException();
		}
		int validRating = validRating(rating);
		@Nullable String normalizedTitle = normalizedTitle(title);
		@Nullable String normalized = normalizedComment(comment);
		this.rating = validRating;
		this.title = normalizedTitle;
		this.comment = normalized;
		this.editedAt = now;
	}

	public void edit(int rating, @Nullable String comment, Instant now) {
		edit(rating, this.title, comment, now);
	}

	/** Oculta la reseña con un motivo de 1..500 caracteres. Solo {@code VISIBLE}; si no, {@link ReviewTransitionException}. */
	public void hide(String reason, UUID adminId, Instant now) {
		if (status != ReviewStatus.VISIBLE) {
			throw new ReviewTransitionException();
		}
		String trimmed = reason.strip();
		if (trimmed.isEmpty() || trimmed.length() > MAX_REASON_LENGTH) {
			throw new IllegalArgumentException("el motivo debe tener entre 1 y 500 caracteres");
		}
		this.status = ReviewStatus.HIDDEN;
		this.hiddenReason = trimmed;
		this.hiddenBy = adminId;
		this.hiddenAt = now;
	}

	/** Vuelve a mostrar la reseña y borra los datos de ocultación. Solo {@code HIDDEN}; si no, {@link ReviewTransitionException}. */
	public void show() {
		if (status != ReviewStatus.HIDDEN) {
			throw new ReviewTransitionException();
		}
		this.status = ReviewStatus.VISIBLE;
		this.hiddenReason = null;
		this.hiddenBy = null;
		this.hiddenAt = null;
	}

	@Override
	public boolean isNew() {
		return newReview;
	}

	@PostPersist
	@PostLoad
	void markNotNew() {
		this.newReview = false;
	}

	private static int validRating(int rating) {
		if (rating < MIN_RATING || rating > MAX_RATING) {
			throw new IllegalArgumentException("la calificación debe estar entre 1 y 5");
		}
		return rating;
	}

	private static @Nullable String normalizedTitle(@Nullable String title) {
		if (title == null) {
			return null;
		}
		String trimmed = title.strip();
		if (trimmed.isEmpty()) {
			return null;
		}
		if (trimmed.length() > MAX_TITLE_LENGTH) {
			throw new IllegalArgumentException("el título admite como máximo 100 caracteres");
		}
		return trimmed;
	}

	private static @Nullable String normalizedComment(@Nullable String comment) {
		if (comment == null) {
			return null;
		}
		String trimmed = comment.strip();
		if (trimmed.isEmpty()) {
			return null;
		}
		if (trimmed.length() > MAX_COMMENT_LENGTH) {
			throw new IllegalArgumentException("el comentario admite como máximo 2000 caracteres");
		}
		return trimmed;
	}

}
