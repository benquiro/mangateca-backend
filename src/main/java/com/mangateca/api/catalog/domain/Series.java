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
@Table(name = "series")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Series {

	@Id
	private UUID id;

	@Column(name = "name", nullable = false, length = 200)
	private String name;

	@Column(name = "description", nullable = false, columnDefinition = "text")
	private String description;

	public static final int NAME_MAX_LENGTH = 200;

	public static Series create(String name, String description) {
		Series series = new Series();
		series.id = UUID.randomUUID();
		series.name = ClassificationNames.require(name, NAME_MAX_LENGTH);
		series.description = requireDescription(description);
		return series;
	}

	public void rename(String name) {
		this.name = ClassificationNames.require(name, NAME_MAX_LENGTH);
	}

	public void describe(String description) {
		this.description = requireDescription(description);
	}

	private static String requireDescription(@Nullable String description) {
		return ClassificationNames.require(description, Integer.MAX_VALUE);
	}

}
