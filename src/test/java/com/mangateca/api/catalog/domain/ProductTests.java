package com.mangateca.api.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class ProductTests {

	private static final Instant NOW = Instant.parse("2026-03-10T12:00:00Z");

	private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

	@Test
	@DisplayName("FR-005: create deja el producto en DRAFT con fechas del reloj, sin versión ni publicación")
	void shouldCreateDraftProductWithClockTimestamps() {
		ProductData data = validData();

		Product product = Product.create(data, CLOCK);

		assertThat(product.getId()).isNotNull();
		assertThat(product.getStatus()).isEqualTo(PublicationStatus.DRAFT);
		assertThat(product.getCreatedAt()).isEqualTo(NOW);
		assertThat(product.getUpdatedAt()).isEqualTo(NOW);
		assertThat(product.getFirstPublishedAt()).isNull();
		assertThat(product.getVersion()).isNull();
		assertThat(product.getTitle()).isEqualTo(data.title());
		assertThat(product.getPrice()).isEqualTo(Money.clp(9990));
		assertThat(product.getIsbn()).isEqualTo(new Isbn("9784088820118"));
	}

	@Test
	@DisplayName("FR-006: create copia autores y géneros en colecciones propias")
	void shouldCopyAuthorsAndGenres() {
		Set<Author> authors = new LinkedHashSet<>(Set.of(Author.create("Eiichiro Oda")));
		Set<Genre> genres = new LinkedHashSet<>(Set.of(Genre.create("Shonen")));
		ProductData data = builder().authors(authors).genres(genres).build();

		Product product = Product.create(data, CLOCK);
		authors.add(Author.create("Otro autor"));
		genres.clear();

		assertThat(product.getAuthors()).hasSize(1);
		assertThat(product.getGenres()).hasSize(1);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidData")
	@DisplayName("FR-007: cada regla de validación rechaza con IllegalArgumentException")
	void shouldRejectInvalidData(String caseName, UnaryOperator<Builder> mutation) {
		ProductData data = mutation.apply(builder()).build();

		assertThatIllegalArgumentException().isThrownBy(() -> Product.create(data, CLOCK));
	}

	static Stream<Arguments> invalidData() {
		return Stream.of(
				invalid("título vacío", b -> b.title("")),
				invalid("título en blanco", b -> b.title("   ")),
				invalid("título nulo", b -> b.title(null)),
				invalid("título de 301", b -> b.title("a".repeat(Product.TITLE_MAX_LENGTH + 1))),
				invalid("sinopsis en blanco", b -> b.synopsis("  ")),
				invalid("sinopsis nula", b -> b.synopsis(null)),
				invalid("idioma en blanco", b -> b.language(" ")),
				invalid("idioma nulo", b -> b.language(null)),
				invalid("idioma de 36", b -> b.language("a".repeat(Product.LANGUAGE_MAX_LENGTH + 1))),
				invalid("pageCount 0", b -> b.pageCount(0)),
				invalid("pageCount negativo", b -> b.pageCount(-1)),
				invalid("autores vacíos", b -> b.authors(Set.of())),
				invalid("autores nulos", b -> b.authors(null)),
				invalid("géneros vacíos", b -> b.genres(Set.of())),
				invalid("géneros nulos", b -> b.genres(null)),
				invalid("editorial nula", b -> b.publisher(null)),
				invalid("type nulo", b -> b.type(null)),
				invalid("publicationDate nula", b -> b.publicationDate(null)),
				invalid("price nulo", b -> b.price(null)),
				invalid("portada nula", b -> b.coverUrl(null)),
				invalid("portada http", b -> b.coverUrl("http://cdn.example.com/portada.jpg")),
				invalid("portada con espacios", b -> b.coverUrl("https://cdn.example.com/mi portada.jpg")),
				invalid("portada de 2049", b -> b.coverUrl(coverOfLength(Product.COVER_URL_MAX_LENGTH + 1))),
				invalid("serie sin volumen", b -> b.series(Series.create("One Piece", "Serie")).volumeNumber(null)),
				invalid("volumen sin serie", b -> b.series(null).volumeNumber(1)),
				invalid("volumen 0", b -> b.series(Series.create("One Piece", "Serie")).volumeNumber(0)),
				invalid("volumen negativo", b -> b.series(Series.create("One Piece", "Serie")).volumeNumber(-1)));
	}

	@Test
	@DisplayName("FR-007: límites exactos aceptados (título 300, idioma 35, portada 2048)")
	void shouldAcceptExactBoundaries() {
		ProductData data = builder().title("a".repeat(Product.TITLE_MAX_LENGTH))
			.language("a".repeat(Product.LANGUAGE_MAX_LENGTH))
			.coverUrl(coverOfLength(Product.COVER_URL_MAX_LENGTH))
			.pageCount(1)
			.build();

		assertThatCode(() -> Product.create(data, CLOCK)).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("FR-007: serie con volumen 1 y producto sin ISBN son válidos")
	void shouldAcceptSeriesVolumeAndMissingIsbn() {
		ProductData data = builder().series(Series.create("One Piece", "Serie")).volumeNumber(1).isbn(null).build();

		Product product = Product.create(data, CLOCK);

		assertThat(product.getVolumeNumber()).isEqualTo(1);
		assertThat(product.getIsbn()).isNull();
	}

	private static Arguments invalid(String name, UnaryOperator<Builder> mutation) {
		return Arguments.of(name, mutation);
	}

	private static String coverOfLength(int length) {
		String prefix = "https://";
		return prefix + "a".repeat(length - prefix.length());
	}

	private static ProductData validData() {
		return builder().build();
	}

	private static Builder builder() {
		return new Builder();
	}

	private static final class Builder {

		private ProductType type = ProductType.MANGA;

		private String title = "One Piece 1";

		private String synopsis = "Luffy comienza su viaje.";

		private Set<Author> authors = Set.of(Author.create("Eiichiro Oda"));

		private Publisher publisher = Publisher.create("Planeta Cómic");

		private Set<Genre> genres = Set.of(Genre.create("Shonen"));

		private Isbn isbn = new Isbn("9784088820118");

		private String language = "Español";

		private int pageCount = 200;

		private LocalDate publicationDate = LocalDate.of(2020, 1, 15);

		private Money price = Money.clp(9990);

		private String coverUrl = "https://cdn.example.com/portada.jpg";

		private Series series;

		private Integer volumeNumber;

		Builder type(ProductType value) {
			this.type = value;
			return this;
		}

		Builder title(String value) {
			this.title = value;
			return this;
		}

		Builder synopsis(String value) {
			this.synopsis = value;
			return this;
		}

		Builder authors(Set<Author> value) {
			this.authors = value;
			return this;
		}

		Builder publisher(Publisher value) {
			this.publisher = value;
			return this;
		}

		Builder genres(Set<Genre> value) {
			this.genres = value;
			return this;
		}

		Builder isbn(Isbn value) {
			this.isbn = value;
			return this;
		}

		Builder language(String value) {
			this.language = value;
			return this;
		}

		Builder pageCount(int value) {
			this.pageCount = value;
			return this;
		}

		Builder publicationDate(LocalDate value) {
			this.publicationDate = value;
			return this;
		}

		Builder price(Money value) {
			this.price = value;
			return this;
		}

		Builder coverUrl(String value) {
			this.coverUrl = value;
			return this;
		}

		Builder series(Series value) {
			this.series = value;
			return this;
		}

		Builder volumeNumber(Integer value) {
			this.volumeNumber = value;
			return this;
		}

		ProductData build() {
			return new ProductData(type, title, synopsis, authors, publisher, genres, isbn, language, pageCount,
					publicationDate, price, coverUrl, series, volumeNumber);
		}

	}

}
