package com.mangateca.api.catalog.domain;

import static com.mangateca.api.catalog.domain.PublicationStatus.DRAFT;
import static com.mangateca.api.catalog.domain.PublicationStatus.PUBLISHED;
import static com.mangateca.api.catalog.domain.PublicationStatus.UNPUBLISHED;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PublicationStatusTests {

	@ParameterizedTest(name = "{0} -> {1} = {2}")
	@DisplayName("FR-014: tabla 3x3 de transiciones de estado de publicación")
	@CsvSource({ "DRAFT, DRAFT, false", "DRAFT, PUBLISHED, true", "DRAFT, UNPUBLISHED, false",
			"PUBLISHED, DRAFT, false", "PUBLISHED, PUBLISHED, false", "PUBLISHED, UNPUBLISHED, true",
			"UNPUBLISHED, DRAFT, false", "UNPUBLISHED, PUBLISHED, true", "UNPUBLISHED, UNPUBLISHED, false" })
	void shouldAllowOnlyDefinedTransitions(PublicationStatus from, PublicationStatus to, boolean expected) {
		assertThat(from.canTransitionTo(to)).isEqualTo(expected);
	}

	@Test
	@DisplayName("FR-014: values() es exactamente DRAFT, PUBLISHED, UNPUBLISHED")
	void shouldExposeExactlyThreeStatesInOrder() {
		assertThat(PublicationStatus.values()).containsExactly(DRAFT, PUBLISHED, UNPUBLISHED);
	}

}
