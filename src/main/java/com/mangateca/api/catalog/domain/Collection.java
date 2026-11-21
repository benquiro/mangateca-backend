package com.mangateca.api.catalog.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Colección editorial: lista ordenada de productos destacada con un identificador legible (FR-015). Se crea en
 * {@code DRAFT}; solo las {@code PUBLISHED} se leen públicamente. La lista de productos vive en
 * {@link CollectionProduct}.
 */
@Entity(name = "CatalogCollection")
@Table(name = "collections")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Collection {

	public static final int SLUG_MAX_LENGTH = 80;

	public static final int TITLE_MAX_LENGTH = 150;

	public static final int DESCRIPTION_MAX_LENGTH = 2000;

	/** Máximo de productos por colección. */
	public static final int MAX_PRODUCTS = 50;

	private static final Pattern SLUG = Pattern.compile("^[a-z0-9]+(-[a-z0-9]+)*$");

	private static final Pattern HTTPS_URL = Pattern.compile("^https://\\S+$");

	@Id
	private UUID id;

	@Column(name = "slug", nullable = false, length = SLUG_MAX_LENGTH)
	private String slug;

	@Column(name = "title", nullable = false, length = TITLE_MAX_LENGTH)
	private String title;

	@Column(name = "description", columnDefinition = "text")
	private @Nullable String description;

	@Column(name = "image_url")
	private @Nullable String imageUrl;

	@Column(name = "position", nullable = false)
	private int position;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 16)
	private CollectionStatus status;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Version
	@Column(name = "version", nullable = false)
	private long version;

	public static Collection create(String slug, String title, @Nullable String description,
			@Nullable String imageUrl, int position, Instant now) {
		Collection collection = new Collection();
		collection.id = UUID.randomUUID();
		collection.status = CollectionStatus.DRAFT;
		collection.createdAt = Objects.requireNonNull(now, "now");
		collection.apply(slug, title, description, imageUrl, position, now);
		return collection;
	}

	public void update(String slug, String title, @Nullable String description, @Nullable String imageUrl,
			int position, Instant now) {
		apply(slug, title, description, imageUrl, position, now);
	}

	/** Publica o retira la colección; repetir el estado actual no cambia nada. */
	public void changeStatus(CollectionStatus status, Instant now) {
		this.status = Objects.requireNonNull(status, "status");
		this.updatedAt = now;
	}

	/** Cambia solo la posición (la unicidad la garantiza quien llama dejando el hueco libre). */
	public void moveTo(int position, Instant now) {
		if (position < 0) {
			throw new IllegalArgumentException("position must be >= 0");
		}
		this.position = position;
		this.updatedAt = Objects.requireNonNull(now, "now");
	}

	/** Marca la colección como modificada (cambió su lista de productos) y sube la versión al guardarla. */
	public void touch(Instant now) {
		this.updatedAt = Objects.requireNonNull(now, "now");
	}

	public boolean isPublished() {
		return this.status == CollectionStatus.PUBLISHED;
	}

	private void apply(String slug, String title, @Nullable String description, @Nullable String imageUrl,
			int position, Instant now) {
		Objects.requireNonNull(slug, "slug");
		Objects.requireNonNull(title, "title");
		if (slug.length() > SLUG_MAX_LENGTH || !SLUG.matcher(slug).matches()) {
			throw new IllegalArgumentException("slug must match " + SLUG.pattern());
		}
		if (title.isBlank() || title.length() > TITLE_MAX_LENGTH) {
			throw new IllegalArgumentException("title must be 1.." + TITLE_MAX_LENGTH + " characters");
		}
		if (description != null && description.length() > DESCRIPTION_MAX_LENGTH) {
			throw new IllegalArgumentException("description must be at most " + DESCRIPTION_MAX_LENGTH + " characters");
		}
		if (imageUrl != null && !HTTPS_URL.matcher(imageUrl).matches()) {
			throw new IllegalArgumentException("imageUrl must be an https URL");
		}
		if (position < 0) {
			throw new IllegalArgumentException("position must be >= 0");
		}
		this.slug = slug;
		this.title = title;
		this.description = description;
		this.imageUrl = imageUrl;
		this.position = position;
		this.updatedAt = now;
	}

}
