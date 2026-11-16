package com.mangateca.api.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import javax.sql.DataSource;

import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.application.query.NamedView;
import com.mangateca.api.catalog.application.query.SearchSuggestionService;
import com.mangateca.api.catalog.application.query.SearchSuggestions;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.catalog.support.QueryCounter;

/** US4 / FR-007, R7: sugerencias por prefijo de palabra, sin mayúsculas ni tildes, solo con publicados. */
@DataJpaTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({ TestcontainersConfiguration.class, SearchSuggestionService.class })
class ProductSuggestionRepositoryIT {

	private static final Instant BASE = Instant.parse("2026-01-01T00:00:00Z");

	@Autowired
	private SearchSuggestionService service;

	@Autowired
	private DataSource dataSource;

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	private CatalogTestData data;

	private UUID publisher;

	@BeforeEach
	void setUp() {
		this.data = new CatalogTestData(JdbcClient.create(this.dataSource));
		this.data.clear();
		this.publisher = this.data.publisher("Editorial");
	}

	@Test
	@DisplayName("US4 escenario 1: «one» da títulos, autores y series de hasta 5 por tipo")
	void shouldSuggestTitlesAuthorsAndSeriesByWordPrefix() {
		UUID oda = this.data.author("Eiichiro Oda");
		UUID onePiece = this.data.series("One Piece", "Piratas");
		this.data.product("One Piece, Vol. 1", this.publisher).authors(oda).series(onePiece, 1).insert();
		this.data.author("Oneshot Writer");
		this.data.product("Otro título", this.publisher).authors(this.data.author("Alguien")).insert();

		SearchSuggestions suggestions = this.service.suggest("one");

		assertThat(suggestions.titles()).extracting(SearchSuggestions.Title::title).containsExactly("One Piece, Vol. 1");
		assertThat(suggestions.series()).extracting(NamedView::name).containsExactly("One Piece");
		assertThat(suggestions.authors()).extracting(NamedView::name).doesNotContain("Oneshot Writer");
	}

	@Test
	@DisplayName("US4 escenario 1: «piece» y «on pi» encuentran «One Piece»; sin mayúsculas ni tildes")
	void shouldMatchAnyWordPrefixIgnoringCaseAndAccents() {
		this.data.product("One Piece, Vol. 1", this.publisher).insert();
		this.data.product("Pokémon Aventuras", this.publisher).insert();

		assertThat(titles("piece")).containsExactly("One Piece, Vol. 1");
		assertThat(titles("on pi")).containsExactly("One Piece, Vol. 1");
		assertThat(titles("POKEMON")).containsExactly("Pokémon Aventuras");
		assertThat(titles("pokémon av")).containsExactly("Pokémon Aventuras");
	}

	@Test
	@DisplayName("US4 escenario 1: como mucho 5 por tipo; títulos del más reciente al más antiguo")
	void shouldLimitToFiveAndOrderTitlesByFirstPublication() {
		for (int i = 0; i < 7; i++) {
			this.data.product("Naruto " + i, this.publisher)
				.createdAt(BASE.plusSeconds(i))
				.authors(this.data.author("Naruto Autor " + i))
				.insert();
		}

		SearchSuggestions suggestions = this.service.suggest("naru");

		assertThat(suggestions.titles()).hasSize(5);
		assertThat(suggestions.titles()).extracting(SearchSuggestions.Title::title)
			.containsExactly("Naruto 6", "Naruto 5", "Naruto 4", "Naruto 3", "Naruto 2");
		assertThat(suggestions.authors()).hasSize(5);
		assertThat(suggestions.authors()).extracting(NamedView::name).isSorted();
	}

	@Test
	@DisplayName("US4: autores y series sin productos publicados, y productos retirados, no aparecen")
	void shouldIgnoreUnpublishedProducts() {
		UUID ghostAuthor = this.data.author("Fantasma Autor");
		UUID ghostSeries = this.data.series("Fantasma Serie", "x");
		this.data.product("Fantasma Borrador", this.publisher)
			.status(PublicationStatus.DRAFT)
			.authors(ghostAuthor)
			.series(ghostSeries, 1)
			.insert();
		this.data.product("Fantasma Retirado", this.publisher)
			.status(PublicationStatus.UNPUBLISHED)
			.authors(ghostAuthor)
			.insert();
		this.data.author("Fantasma Sin Libros");

		SearchSuggestions suggestions = this.service.suggest("fantasma");

		assertThat(suggestions.titles()).isEmpty();
		assertThat(suggestions.authors()).isEmpty();
		assertThat(suggestions.series()).isEmpty();
	}

	@Test
	@DisplayName("US4: el texto con operadores de tsquery no rompe la consulta ni inyecta operadores")
	void shouldTreatOperatorsAsPlainText() {
		this.data.product("One Piece", this.publisher).insert();

		for (String hostile : List.of("one & piece", "one | nada", "!one", "one:*", "(one)", "o'ne", "one) | (piece",
				"one <-> piece", "'", "&|!:()")) {
			SearchSuggestions suggestions = this.service.suggest(hostile);
			assertThat(suggestions).as(hostile).isNotNull();
		}
		assertThat(titles("one & piece")).containsExactly("One Piece");
		assertThat(titles("!one | zzz")).isEmpty();
		assertThat(titles("one:*")).containsExactly("One Piece");
	}

	@Test
	@DisplayName("US4 escenario 2: menos de 2 caracteres útiles da listas vacías sin consultar la base de datos")
	void shouldReturnEmptyWithoutQueryingForShortText() {
		this.data.product("One Piece", this.publisher).insert();
		QueryCounter queries = new QueryCounter(this.entityManagerFactory);

		for (String text : new String[] { "o", " o ", "!", "&", "", "  ", "-o-" }) {
			queries.reset();
			SearchSuggestions suggestions = this.service.suggest(text);
			assertThat(suggestions.titles()).as(text).isEmpty();
			assertThat(suggestions.authors()).as(text).isEmpty();
			assertThat(suggestions.series()).as(text).isEmpty();
			assertThat(queries.count()).as(text).isZero();
		}
		assertThat(titles("on")).containsExactly("One Piece");
	}

	private List<String> titles(String text) {
		return this.service.suggest(text).titles().stream().map(SearchSuggestions.Title::title).toList();
	}

}
