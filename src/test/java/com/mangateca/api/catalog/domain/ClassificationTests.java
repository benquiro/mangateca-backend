package com.mangateca.api.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class ClassificationTests {

	private record Kind(String label, int maxLength, Function<String, Object> create,
			Function<Object, String> nameOf, Renamer renamer) {

		@Override
		public String toString() {
			return label;
		}
	}

	@FunctionalInterface
	private interface Renamer {

		void rename(Object entity, String name);

	}

	private static Stream<Arguments> kinds() {
		return Stream.of(
				new Kind("Author", Author.NAME_MAX_LENGTH, Author::create, e -> ((Author) e).getName(),
						(e, n) -> ((Author) e).rename(n)),
				new Kind("Publisher", Publisher.NAME_MAX_LENGTH, Publisher::create, e -> ((Publisher) e).getName(),
						(e, n) -> ((Publisher) e).rename(n)),
				new Kind("Genre", Genre.NAME_MAX_LENGTH, Genre::create, e -> ((Genre) e).getName(),
						(e, n) -> ((Genre) e).rename(n)),
				new Kind("Series", Series.NAME_MAX_LENGTH, n -> Series.create(n, "Descripción"),
						e -> ((Series) e).getName(), (e, n) -> ((Series) e).rename(n)))
			.map(Arguments::of);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("kinds")
	@DisplayName("FR-001: create recorta el nombre")
	void shouldTrimNameWhenCreating(Kind kind) {
		Object entity = kind.create().apply(" Acción ");

		assertThat(kind.nameOf().apply(entity)).isEqualTo("Acción");
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("kinds")
	@DisplayName("FR-001: rename recorta el nombre y cambia el valor")
	void shouldTrimAndChangeNameWhenRenaming(Kind kind) {
		Object entity = kind.create().apply("Original");

		kind.renamer().rename(entity, " Acción ");

		assertThat(kind.nameOf().apply(entity)).isEqualTo("Acción");
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("kinds")
	@DisplayName("FR-001: create asigna un id no nulo y distinto en cada llamada")
	void shouldAssignDistinctNonNullIdWhenCreating(Kind kind) {
		Object first = kind.create().apply("Uno");
		Object second = kind.create().apply("Uno");

		assertThat(idOf(first)).isNotNull();
		assertThat(idOf(second)).isNotNull().isNotEqualTo(idOf(first));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("kinds")
	@DisplayName("FR-001 / Edge Cases: create rechaza null, vacío y blanco")
	void shouldRejectNullEmptyOrBlankNameWhenCreating(Kind kind) {
		for (String invalid : new String[] { null, "", "   " }) {
			assertThatIllegalArgumentException().isThrownBy(() -> kind.create().apply(invalid));
		}
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("kinds")
	@DisplayName("FR-001 / Edge Cases: rename rechaza null, vacío y blanco sin modificar el nombre")
	void shouldRejectNullEmptyOrBlankNameWhenRenaming(Kind kind) {
		Object entity = kind.create().apply("Original");

		for (String invalid : new String[] { null, "", "   " }) {
			assertThatIllegalArgumentException().isThrownBy(() -> kind.renamer().rename(entity, invalid));
		}
		assertThat(kind.nameOf().apply(entity)).isEqualTo("Original");
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("kinds")
	@DisplayName("FR-001: longitud máxima exacta aceptada y +1 rechazada, medida tras recortar")
	void shouldEnforceMaxLengthAfterTrimming(Kind kind) {
		String exact = "a".repeat(kind.maxLength());
		String tooLong = "a".repeat(kind.maxLength() + 1);
		Object entity = kind.create().apply("Original");

		assertThatCode(() -> kind.create().apply(" " + exact + " ")).doesNotThrowAnyException();
		assertThatCode(() -> kind.renamer().rename(entity, " " + exact + " ")).doesNotThrowAnyException();
		assertThatIllegalArgumentException().isThrownBy(() -> kind.create().apply(tooLong));
		assertThatIllegalArgumentException().isThrownBy(() -> kind.renamer().rename(entity, " " + tooLong + " "));
	}

	@org.junit.jupiter.api.Test
	@DisplayName("FR-001: los límites de longitud son 200 (autores, editoriales, series) y 100 (géneros)")
	void shouldExposeDocumentedMaxLengths() {
		assertThat(Author.NAME_MAX_LENGTH).isEqualTo(200);
		assertThat(Publisher.NAME_MAX_LENGTH).isEqualTo(200);
		assertThat(Series.NAME_MAX_LENGTH).isEqualTo(200);
		assertThat(Genre.NAME_MAX_LENGTH).isEqualTo(100);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", "   " })
	@DisplayName("FR-001: Series.create rechaza descripción nula, vacía o en blanco")
	void shouldRejectInvalidDescriptionWhenCreatingSeries(String description) {
		assertThatIllegalArgumentException().isThrownBy(() -> Series.create("Dragon Ball", description));
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", "   " })
	@DisplayName("FR-001: Series.describe rechaza descripción nula, vacía o en blanco sin modificarla")
	void shouldRejectInvalidDescriptionWhenDescribingSeries(String description) {
		Series series = Series.create("Dragon Ball", "Original");

		assertThatIllegalArgumentException().isThrownBy(() -> series.describe(description));
		assertThat(series.getDescription()).isEqualTo("Original");
	}

	@org.junit.jupiter.api.Test
	@DisplayName("FR-001: Series.describe válida cambia el valor")
	void shouldChangeDescriptionWhenDescribingSeries() {
		Series series = Series.create("Dragon Ball", "Original");

		series.describe("Nueva descripción");

		assertThat(series.getDescription()).isEqualTo("Nueva descripción");
	}

	private static Object idOf(Object entity) {
		return switch (entity) {
			case Author a -> a.getId();
			case Publisher p -> p.getId();
			case Genre g -> g.getId();
			case Series s -> s.getId();
			default -> throw new IllegalArgumentException(entity.getClass().getName());
		};
	}

}
