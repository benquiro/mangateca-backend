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
@Table(name = "publishers")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Publisher {

	@Id
	private UUID id;

	@Column(name = "name", nullable = false, length = 200)
	private String name;

	@Column(name = "description")
	private @Nullable String description;

	@Column(name = "image_url")
	private @Nullable String imageUrl;

	public static final int NAME_MAX_LENGTH = 200;

	public static Publisher create(String name) {
		Publisher entity = new Publisher();
		entity.id = UUID.randomUUID();
		entity.name = ClassificationNames.require(name, NAME_MAX_LENGTH);
		return entity;
	}

	public void rename(String name) {
		this.name = ClassificationNames.require(name, NAME_MAX_LENGTH);
	}

	/** Sustituye la ficha pública completa; {@code null} o vacío borra el campo. */
	public void updateProfile(@Nullable String description, @Nullable String imageUrl) {
		String validText = ClassificationProfile.text(description);
		String validImage = ClassificationProfile.imageUrl(imageUrl);
		this.description = validText;
		this.imageUrl = validImage;
	}

}
