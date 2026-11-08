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
@Table(name = "genres")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Genre {

	@Id
	private UUID id;

	@Column(name = "name", nullable = false, length = 100)
	private String name;

	public static final int NAME_MAX_LENGTH = 100;

	public static Genre create(String name) {
		Genre entity = new Genre();
		entity.id = UUID.randomUUID();
		entity.name = ClassificationNames.require(name, NAME_MAX_LENGTH);
		return entity;
	}

	public void rename(String name) {
		this.name = ClassificationNames.require(name, NAME_MAX_LENGTH);
	}

}
