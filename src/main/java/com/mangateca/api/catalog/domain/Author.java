package com.mangateca.api.catalog.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "authors")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Author {

	@Id
	private UUID id;

	@Column(name = "name", nullable = false, length = 200)
	private String name;

	@Column(name = "biography")
	private @Nullable String biography;

	@Column(name = "image_url")
	private @Nullable String imageUrl;

	public static final int NAME_MAX_LENGTH = 200;

	public static Author create(String name) {
		Author entity = new Author();
		entity.id = UUID.randomUUID();
		entity.name = ClassificationNames.require(name, NAME_MAX_LENGTH);
		return entity;
	}

	public void rename(String name) {
		this.name = ClassificationNames.require(name, NAME_MAX_LENGTH);
	}

	/** Sustituye la ficha pública completa; {@code null} o vacío borra el campo. */
	public void updateProfile(@Nullable String biography, @Nullable String imageUrl) {
		String validText = ClassificationProfile.text(biography);
		String validImage = ClassificationProfile.imageUrl(imageUrl);
		this.biography = validText;
		this.imageUrl = validImage;
	}

}
