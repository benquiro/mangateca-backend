package com.mangateca.api.catalog.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "authors")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Author {

	@Id
	private UUID id;

	@Column(name = "name", nullable = false, length = 200)
	private String name;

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

}
