package com.mangateca.api.catalog.application.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import javax.sql.DataSource;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.Hibernate;
import org.hibernate.Session;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.application.CatalogNotFoundException;
import com.mangateca.api.catalog.domain.Product;
import com.mangateca.api.catalog.domain.ProductRanking;
import com.mangateca.api.catalog.domain.ProductSearchCriteria;
import com.mangateca.api.catalog.domain.ProductType;
import com.mangateca.api.catalog.Money;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.catalog.support.QueryCounter;

@DataJpaTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({ TestcontainersConfiguration.class, ProductQueryService.class })
class ProductQueryServiceIT {

	private static final Instant BASE = Instant.parse("2025-01-01T00:00:00Z");

	private static final long EXPECTED_STATEMENTS_PER_SEARCH = 3;

	private static final Sort DEFAULT_SORT = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

	@Autowired
	private ProductQueryService service;

	@Autowired
	private EntityManager entityManager;

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	@Autowired
	private DataSource dataSource;

	private CatalogTestData data;

	private UUID publisher;

	@BeforeEach
	void setUp() {
		this.data = new CatalogTestData(JdbcClient.create(this.dataSource));
		this.data.clear();
		this.publisher = this.data.publisher("Editorial Test");
	}

	@Test
	@DisplayName("US1 Escenario 1 / FR-001, FR-002: primera página con 20 publicados, más recientes primero")
	void shouldReturnFirstPageOfPublishedProductsNewestFirst() {
		for (int i = 0; i < 25; i++) {
			this.data.product("Publicado " + i, this.publisher).createdAt(BASE.plusSeconds(i)).insert();
		}
		for (int i = 0; i < 3; i++) {
			this.data.product("Borrador " + i, this.publisher)
				.status(PublicationStatus.UNPUBLISHED)
				.createdAt(BASE.plusSeconds(100 + i))
				.insert();
		}
		this.entityManager.clear();

		Page<Product> page = this.service.search(ProductSearchCriteria.NONE, PageRequest.of(0, 20, DEFAULT_SORT));

		assertThat(page.getContent()).hasSize(20);
		assertThat(page.getTotalElements()).isEqualTo(25);
		assertThat(page.getTotalPages()).isEqualTo(2);
		assertThat(page.getContent()).extracting(Product::getStatus).containsOnly(PublicationStatus.PUBLISHED);
		assertThat(page.getContent()).extracting(Product::getTitle)
			.containsExactlyElementsOf(IntStream.rangeClosed(5, 24)
				.boxed()
				.sorted(Comparator.reverseOrder())
				.map(i -> "Publicado " + i)
				.toList());
	}

	@Test
	@DisplayName("US1 Escenario 1 / Constitución IV: el número de sentencias SQL no crece con el tamaño de página (sin N+1)")
	void shouldIssueSameNumberOfStatementsRegardlessOfPageSize() {
		UUID series = this.data.series("Serie Test", "Descripción");
		UUID authorA = this.data.author("Autor A");
		UUID authorB = this.data.author("Autor B");
		for (int i = 0; i < 25; i++) {
			this.data.product("Producto " + i, this.publisher)
				.createdAt(BASE.plusSeconds(i))
				.series(series, i + 1)
				.authors(authorA, authorB)
				.insert();
		}
		Statistics statistics = this.entityManager.unwrap(Session.class).getSessionFactory().getStatistics();

		long singleItemStatements = statementsForSearch(statistics, PageRequest.of(0, 1, DEFAULT_SORT), 1);
		long fullPageStatements = statementsForSearch(statistics, PageRequest.of(0, 20, DEFAULT_SORT), 20);

		assertThat(fullPageStatements).isEqualTo(singleItemStatements);
		// Exactamente ids de la página + count + carga con fetch de relaciones. Una paginación en memoria
		// (fetch join + límite sobre colección) emitiría menos sentencias y no respetaría el límite en BD.
		assertThat(fullPageStatements).isEqualTo(EXPECTED_STATEMENTS_PER_SEARCH);
	}

	private long statementsForSearch(Statistics statistics, Pageable pageable, int expectedSize) {
		this.entityManager.flush();
		this.entityManager.clear();
		statistics.clear();

		Page<Product> page = this.service.search(ProductSearchCriteria.NONE, pageable);

		assertThat(page.getContent()).hasSize(expectedSize);
		for (Product product : page.getContent()) {
			assertThat(Hibernate.isInitialized(product.getAuthors())).isTrue();
			assertThat(product.getAuthors()).hasSize(2);
			assertThat(Hibernate.isInitialized(product.getSeries())).isTrue();
			assertThat(product.getSeries()).isNotNull();
		}
		return statistics.getPrepareStatementCount();
	}

	@Test
	@DisplayName("US1 Escenario 3 / FR-004: una página fuera de rango devuelve contenido vacío y el total real")
	void shouldReturnEmptyContentWhenPageIsBeyondLastPage() {
		for (int i = 0; i < 45; i++) {
			this.data.product("Producto " + i, this.publisher).createdAt(BASE.plusSeconds(i)).insert();
		}
		this.entityManager.clear();

		Page<Product> page = this.service.search(ProductSearchCriteria.NONE, PageRequest.of(50, 20, DEFAULT_SORT));

		assertThat(page.getContent()).isEmpty();
		assertThat(page.getTotalElements()).isEqualTo(45);
	}

	static Stream<Arguments> sortCases() {
		return Stream.of(Arguments.of("title", Sort.Direction.ASC), Arguments.of("price", Sort.Direction.DESC),
				Arguments.of("publicationDate", Sort.Direction.DESC), Arguments.of("createdAt", Sort.Direction.ASC));
	}

	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("sortCases")
	@DisplayName("US1 Escenario 4 / FR-002: el orden pedido se respeta y los empates se resuelven por id")
	void shouldSortByRequestedPropertyWithIdAsTieBreaker(String property, Sort.Direction direction) {
		// Seis productos en tres grupos de dos con el mismo valor en cualquier propiedad ordenable.
		List<UUID> ids = new ArrayList<>();
		List<String> titles = List.of("Alfa", "Alfa", "Beta", "Beta", "Gamma", "Gamma");
		for (int i = 0; i < titles.size(); i++) {
			int group = i / 2;
			ids.add(this.data.product(titles.get(i), this.publisher)
				.price(1000L * (group + 1))
				.publicationDate(LocalDate.of(2020 + group, 1, 1))
				.createdAt(BASE.plusSeconds(group))
				.insert());
		}
		this.entityManager.clear();
		Sort sort = Sort.by(new Sort.Order(direction, property), new Sort.Order(direction, "id"));

		Page<Product> page = this.service.search(ProductSearchCriteria.NONE, PageRequest.of(0, 20, sort));

		Comparator<Product> byProperty = propertyComparator(property);
		// Los UUID se ordenan en PostgreSQL byte a byte, equivalente al orden de su texto hexadecimal.
		Comparator<Product> byId = Comparator.comparing(p -> p.getId().toString());
		Comparator<Product> expected = direction.isAscending() ? byProperty.thenComparing(byId)
				: byProperty.reversed().thenComparing(byId.reversed());
		List<Product> actual = page.getContent();
		assertThat(actual).hasSize(ids.size());
		assertThat(actual).extracting(Product::getId).containsExactlyElementsOf(actual.stream().sorted(expected).map(Product::getId).toList());
		// Repetible: una segunda ejecución devuelve exactamente la misma secuencia.
		this.entityManager.clear();
		assertThat(this.service.search(ProductSearchCriteria.NONE, PageRequest.of(0, 20, sort)).getContent())
			.extracting(Product::getId)
			.containsExactlyElementsOf(actual.stream().map(Product::getId).toList());
	}

	private static Comparator<Product> propertyComparator(String property) {
		return switch (property) {
			case "title" -> Comparator.comparing(Product::getTitle);
			case "price" -> Comparator.comparing(Product::getPrice);
			case "publicationDate" -> Comparator.comparing(Product::getPublicationDate);
			case "createdAt" -> Comparator.comparing(Product::getCreatedAt);
			default -> throw new IllegalArgumentException(property);
		};
	}

	@Test
	@DisplayName("US3 Escenario 1 / FR-009, Constitución IV: detalle completo en una sola sentencia SQL y sin cargas perezosas")
	void shouldReturnFullDetailWithSingleStatement() {
		UUID series = this.data.series("Serie Test", "Descripción");
		UUID authorA = this.data.author("Autor A");
		UUID authorB = this.data.author("Autor B");
		UUID genreA = this.data.genre("Accion");
		UUID genreB = this.data.genre("Aventura");
		UUID id = this.data.product("Detalle", this.publisher)
			.series(series, 4)
			.authors(authorA, authorB)
			.genres(genreA, genreB)
			.insert();
		this.entityManager.flush();
		this.entityManager.clear();
		Statistics statistics = this.entityManager.unwrap(Session.class).getSessionFactory().getStatistics();
		statistics.clear();

		Product product = this.service.detail(id);
		long statements = statistics.getPrepareStatementCount();
		this.entityManager.clear();

		assertThat(statements).isEqualTo(1);
		assertThat(product.getId()).isEqualTo(id);
		assertThat(product.getTitle()).isEqualTo("Detalle");
		assertThat(product.getAuthors()).extracting(a -> a.getName()).containsExactlyInAnyOrder("Autor A", "Autor B");
		assertThat(product.getGenres()).extracting(g -> g.getName()).containsExactlyInAnyOrder("Accion", "Aventura");
		assertThat(product.getPublisher().getName()).isEqualTo("Editorial Test");
		assertThat(product.getSeries().getName()).isEqualTo("Serie Test");
		assertThat(product.getVolumeNumber()).isEqualTo(4);
	}

	@Test
	@DisplayName("US3 Escenario 2 / FR-010: no publicado e inexistente lanzan la misma CatalogNotFoundException")
	void shouldThrowIndistinguishableNotFoundForUnpublishedAndMissingProduct() {
		UUID unpublished = this.data.product("Borrador", this.publisher).status(PublicationStatus.UNPUBLISHED).insert();
		this.entityManager.clear();

		Throwable forUnpublished = catchThrowable(() -> this.service.detail(unpublished));
		Throwable forMissing = catchThrowable(() -> this.service.detail(UUID.randomUUID()));

		assertThat(forUnpublished).isInstanceOf(CatalogNotFoundException.class);
		assertThat(forMissing).isInstanceOf(CatalogNotFoundException.class);
		CatalogNotFoundException a = (CatalogNotFoundException) forUnpublished;
		CatalogNotFoundException b = (CatalogNotFoundException) forMissing;
		assertThat(a.getStatusCode()).isEqualTo(b.getStatusCode());
		assertThat(a.getStatusCode().value()).isEqualTo(404);
		assertThat(a.getMessage()).isEqualTo(b.getMessage());
		assertThat(a.getBody().getType()).isEqualTo(b.getBody().getType());
		assertThat(a.getBody().getTitle()).isEqualTo(b.getBody().getTitle());
		assertThat(a.getBody().getDetail()).isEqualTo(b.getBody().getDetail());
		assertThat(a.getBody().getDetail()).doesNotContain(unpublished.toString());
	}

	static Stream<Sort> volumesPageableSorts() {
		return Stream.of(Sort.unsorted(), Sort.by(Sort.Direction.DESC, "volumeNumber"),
				Sort.by(Sort.Direction.DESC, "title"), Sort.by("volumeNumber"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("volumesPageableSorts")
	@DisplayName("US4 Escenario 1 / FR-011, FR-020 (T045): solo publicados [1, 3], por número ascendente, ignora el Sort del Pageable")
	void shouldReturnOnlyPublishedVolumesOrderedByNumberRegardlessOfPageableSort(Sort sort) {
		UUID series = this.data.series("Serie Test", "Descripción");
		this.data.product("Volumen 3", this.publisher).series(series, 3).insert();
		this.data.product("Volumen 2", this.publisher)
			.series(series, 2)
			.status(PublicationStatus.UNPUBLISHED)
			.insert();
		this.data.product("Volumen 1", this.publisher).series(series, 1).insert();
		this.entityManager.clear();

		Page<Product> page = this.service.volumes(series, PageRequest.of(0, 20, sort));

		assertThat(page.getContent()).extracting(Product::getVolumeNumber).containsExactly(1, 3);
		assertThat(page.getTotalElements()).isEqualTo(2);
	}

	@Test
	@DisplayName("US4 Escenario 3 / FR-011: serie inexistente lanza CatalogNotFoundException")
	void shouldThrowNotFoundWhenSeriesDoesNotExist() {
		Throwable thrown = catchThrowable(
				() -> this.service.volumes(UUID.randomUUID(), PageRequest.of(0, 20, Sort.by("volumeNumber"))));

		assertThat(thrown).isInstanceOf(CatalogNotFoundException.class);
	}

	@Test
	@DisplayName("US4 Escenario 3 / FR-011, FR-020: serie sin volúmenes publicados lanza CatalogNotFoundException")
	void shouldThrowNotFoundWhenSeriesHasNoPublishedVolumes() {
		UUID series = this.data.series("Serie Vacía", "Descripción");
		this.data.product("Borrador", this.publisher).series(series, 1).status(PublicationStatus.UNPUBLISHED).insert();
		this.entityManager.clear();

		Throwable thrown = catchThrowable(() -> this.service.volumes(series, PageRequest.of(0, 20, Sort.by("volumeNumber"))));

		assertThat(thrown).isInstanceOf(CatalogNotFoundException.class);
	}

	@Test
	@DisplayName("031 US1-1 / FR-005: monster ordena por jerarquía exacta (2 exacto, 3 prefijo, 4 palabra, 5 parcial, 6 autor) y una sola vez si coincide en ambos")
	void shouldOrderByRelevanceHierarchyAcrossTitleAndAuthor() {
		UUID monsterini = this.data.author("Monsterini");
		UUID otroAutor = this.data.author("Autor Neutro");
		// Insertados en orden inverso y con fechas más recientes en los peores niveles para descartar orden por fecha.
		this.data.product("La casa del lago", this.publisher)
			.authors(monsterini)
			.createdAt(BASE.plusSeconds(60))
			.insert();
		this.data.product("Little Monsters", this.publisher)
			.authors(otroAutor)
			.createdAt(BASE.plusSeconds(50))
			.insert();
		this.data.product("El pequeño Monster", this.publisher)
			.authors(otroAutor)
			.createdAt(BASE.plusSeconds(40))
			.insert();
		this.data.product("Monster Hunter Stories", this.publisher)
			.authors(monsterini)
			.createdAt(BASE.plusSeconds(30))
			.insert();
		this.data.product("Monster", this.publisher)
			.authors(otroAutor)
			.createdAt(BASE.plusSeconds(20))
			.insert();
		this.data.product("Monster oculto", this.publisher)
			.status(PublicationStatus.UNPUBLISHED)
			.createdAt(BASE.plusSeconds(100))
			.insert();
		this.entityManager.clear();

		Page<Product> page = this.service.search(text("monster"), PageRequest.of(0, 20));

		assertThat(page.getTotalElements()).isEqualTo(5);
		assertThat(page.getContent()).extracting(Product::getTitle)
			.containsExactly("Monster", "Monster Hunter Stories", "El pequeño Monster", "Little Monsters",
					"La casa del lago");
	}

	@Test
	@DisplayName("031 FR-005: palabras en campos distintos toman el peor nivel (monster urasawa en nivel 6 detrás de título)")
	void shouldRankMixedFieldMatchByWorstWordLevel() {
		UUID urasawa = this.data.author("Naoki Urasawa");
		this.data.product("Monster", this.publisher).authors(urasawa).createdAt(BASE.plusSeconds(10)).insert();
		this.data.product("Guía Monster Urasawa", this.publisher)
			.createdAt(BASE.plusSeconds(5))
			.insert();
		this.entityManager.clear();

		Page<Product> page = this.service.search(text("monster urasawa"), PageRequest.of(0, 20));

		assertThat(page.getContent()).extracting(Product::getTitle)
			.containsExactly("Guía Monster Urasawa", "Monster");
	}

	@Test
	@DisplayName("031 US1-2 / FR-005: búsqueda por ISBN (con y sin guiones) deja ese producto en nivel 1")
	void shouldRankExactIsbnMatchFirstWithAndWithoutHyphens() {
		this.data.product("Catálogo 9784088820118", this.publisher)
			.createdAt(BASE.plusSeconds(50))
			.insert();
		this.data.product("Volumen Objetivo", this.publisher)
			.isbn("9784088820118")
			.createdAt(BASE.plusSeconds(10))
			.insert();
		this.entityManager.clear();

		Page<Product> withHyphens = this.service.search(text("978-4-08-882011-8"), PageRequest.of(0, 20));
		Page<Product> plain = this.service.search(text("9784088820118"), PageRequest.of(0, 20));

		assertThat(withHyphens.getContent()).extracting(Product::getTitle).containsExactly("Volumen Objetivo");
		assertThat(plain.getContent()).extracting(Product::getTitle)
			.containsExactly("Volumen Objetivo", "Catálogo 9784088820118");
	}

	@Test
	@DisplayName("031 US1-3 / FR-006: desempate por first_published_at DESC e id ASC y paginación estable sin repetidos ni huecos")
	void shouldBreakTiesByFirstPublishedAtDescThenIdAscAndPaginateWithoutGaps() {
		UUID sameInstantA = this.data.product("Monster Alfa", this.publisher)
			.createdAt(BASE.plusSeconds(20))
			.insert();
		UUID sameInstantB = this.data.product("Monster Beta", this.publisher)
			.createdAt(BASE.plusSeconds(20))
			.insert();
		UUID older = this.data.product("Monster Antiguo", this.publisher)
			.createdAt(BASE.plusSeconds(10))
			.insert();
		UUID exactNewer = this.data.product("Monster", this.publisher)
			.createdAt(BASE.plusSeconds(5))
			.insert();
		UUID partial = this.data.product("Supermonster", this.publisher)
			.createdAt(BASE.plusSeconds(99))
			.insert();
		this.entityManager.clear();

		List<UUID> expectedTied = Stream.of(sameInstantA, sameInstantB)
			.sorted(Comparator.comparing(UUID::toString))
			.toList();
		List<UUID> expectedAll = new ArrayList<>();
		expectedAll.add(exactNewer);
		expectedAll.addAll(expectedTied);
		expectedAll.add(older);
		expectedAll.add(partial);

		Page<Product> full = this.service.search(text("monster"), PageRequest.of(0, 20));
		assertThat(full.getTotalElements()).isEqualTo(5);
		assertThat(full.getContent()).extracting(Product::getId).containsExactlyElementsOf(expectedAll);

		List<UUID> paged = new ArrayList<>();
		for (int p = 0; p < 3; p++) {
			Page<Product> slice = this.service.search(text("monster"), PageRequest.of(p, 2));
			assertThat(slice.getTotalElements()).isEqualTo(5);
			paged.addAll(slice.getContent().stream().map(Product::getId).toList());
		}
		assertThat(paged).containsExactlyElementsOf(expectedAll);
	}

	@Test
	@DisplayName("031 US1-4 / FR-004: filtros combinados con q devuelven solo los coincidentes en orden de relevancia")
	void shouldCombineAllFiltersWithRelevanceOrder() {
		UUID action = this.data.genre("Acción");
		UUID drama = this.data.genre("Drama");
		UUID author = this.data.author("Autor Filtro");
		UUID otherPublisher = this.data.publisher("Otra Editorial");
		UUID series = this.data.series("Serie Filtro", "Desc");
		this.data.product("Monster", this.publisher)
			.type(ProductType.MANGA)
			.genres(action)
			.authors(author)
			.series(series, 1)
			.price(5000)
			.insert();
		this.data.product("Monster Hunter", this.publisher)
			.type(ProductType.MANGA)
			.genres(action)
			.authors(author)
			.series(series, 2)
			.price(8000)
			.insert();
		// Descartados por algún filtro:
		this.data.product("Monster Libro", this.publisher)
			.type(ProductType.LIBRO)
			.genres(action)
			.authors(author)
			.series(series, 3)
			.price(5000)
			.insert();
		this.data.product("Monster Drama", this.publisher)
			.type(ProductType.MANGA)
			.genres(drama)
			.authors(author)
			.series(series, 4)
			.price(5000)
			.insert();
		this.data.product("Monster Otro Autor", this.publisher)
			.type(ProductType.MANGA)
			.genres(action)
			.series(series, 5)
			.price(5000)
			.insert();
		this.data.product("Monster Otra Editorial", otherPublisher)
			.type(ProductType.MANGA)
			.genres(action)
			.authors(author)
			.series(series, 6)
			.price(5000)
			.insert();
		this.data.product("Monster Sin Serie", this.publisher)
			.type(ProductType.MANGA)
			.genres(action)
			.authors(author)
			.price(5000)
			.insert();
		this.data.product("Monster Caro", this.publisher)
			.type(ProductType.MANGA)
			.genres(action)
			.authors(author)
			.series(series, 7)
			.price(15000)
			.insert();
		this.entityManager.clear();

		ProductSearchCriteria criteria = new ProductSearchCriteria("monster", ProductType.MANGA, action, author,
				this.publisher, series, Money.clp(4000), Money.clp(10000));
		Page<Product> page = this.service.search(criteria, PageRequest.of(0, 20));

		assertThat(page.getTotalElements()).isEqualTo(2);
		assertThat(page.getContent()).extracting(Product::getTitle).containsExactly("Monster", "Monster Hunter");
	}

	@Test
	@DisplayName("031 FR-001 / FR-005: espacios repetidos clasifican igual que un espacio simple")
	void shouldCollapseRepeatedSpacesBeforeRanking() {
		this.data.product("Monster Hunter", this.publisher).createdAt(BASE.plusSeconds(10)).insert();
		this.data.product("Monster Hunter Stories", this.publisher).createdAt(BASE.plusSeconds(20)).insert();
		this.data.product("Guía Monster de Hunter", this.publisher).createdAt(BASE.plusSeconds(30)).insert();
		this.entityManager.clear();

		Page<Product> collapsed = this.service.search(text("  monster   hunter "), PageRequest.of(0, 20));
		Page<Product> normal = this.service.search(text("monster hunter"), PageRequest.of(0, 20));

		assertThat(collapsed.getContent()).extracting(Product::getTitle)
			.containsExactly("Monster Hunter", "Monster Hunter Stories", "Guía Monster de Hunter");
		assertThat(collapsed.getContent()).extracting(Product::getId)
			.containsExactlyElementsOf(normal.getContent().stream().map(Product::getId).toList());
	}

	@Test
	@DisplayName("031 FR-008: caracteres especiales con orden por relevancia son literales y 100%_ queda en nivel 3 sin coincidir con 1000 Real")
	void shouldTreatSpecialCharactersAsLiteralsDuringRelevanceSearch() {
		this.data.product("100%_Real", this.publisher).createdAt(BASE.plusSeconds(10)).insert();
		this.data.product("Mi 100%_Real Edicion", this.publisher).createdAt(BASE.plusSeconds(20)).insert();
		this.data.product("1000 Real", this.publisher).createdAt(BASE.plusSeconds(30)).insert();
		this.data.product("Simbolos %_\\\"'&|!: fin", this.publisher).createdAt(BASE.plusSeconds(40)).insert();
		this.entityManager.clear();

		Page<Product> wildcardPrefix = this.service.search(text("100%_"), PageRequest.of(0, 20));
		assertThat(wildcardPrefix.getContent()).extracting(Product::getTitle)
			.containsExactly("100%_Real", "Mi 100%_Real Edicion");

		for (String special : List.of("%", "_", "\\", "\"", "'", "&", "|", "!", ":")) {
			Page<Product> result = this.service.search(text(special), PageRequest.of(0, 20));
			assertThat(result.getContent()).extracting(Product::getTitle).contains("Simbolos %_\\\"'&|!: fin");
		}
	}

	@Test
	@DisplayName("031 FR-004: orden explícito price,desc se respeta incluso con q")
	void shouldRespectExplicitSortWhenQueryIsPresent() {
		this.data.product("Monster", this.publisher).price(1000).insert();
		this.data.product("Supermonster", this.publisher).price(9000).insert();
		this.entityManager.clear();

		Page<Product> page = this.service.search(text("monster"),
				PageRequest.of(0, 20, Sort.by(Sort.Order.desc("price"), Sort.Order.desc("id"))));

		assertThat(page.getContent()).extracting(Product::getTitle).containsExactly("Supermonster", "Monster");
	}

	@Test
	@DisplayName("031 Constitución IV: la búsqueda ordenada por relevancia emite exactamente 3 sentencias (sin N+1)")
	void shouldIssueThreeStatementsWhenOrderedByRelevance() {
		UUID series = this.data.series("Serie Relevancia", "Desc");
		UUID author = this.data.author("Autor Relevancia");
		for (int i = 0; i < 6; i++) {
			this.data.product("Monster " + i, this.publisher)
				.authors(author)
				.series(series, i + 1)
				.createdAt(BASE.plusSeconds(i))
				.insert();
		}
		this.entityManager.flush();
		this.entityManager.clear();
		QueryCounter counter = new QueryCounter(this.entityManagerFactory);
		counter.reset();

		Page<Product> page = this.service.search(text("monster"), PageRequest.of(0, 3));

		assertThat(page.getContent()).hasSize(3);
		assertThat(page.getTotalElements()).isEqualTo(6);
		assertThat(counter.count()).isEqualTo(EXPECTED_STATEMENTS_PER_SEARCH);
	}

	@Test
	@DisplayName("031 US2-4 / FR-005: escalera completa monster niveles 2->8 (título antes que autor, serie y sinopsis)")
	void shouldRankMonsterAcrossAllLevels2To8() {
		UUID monsterini = this.data.author("Monsterini");
		UUID otroAutor = this.data.author("Autor Neutro");
		UUID serieMonster = this.data.series("Monster Rancher", "Serie");
		UUID otraSerie = this.data.series("Aventuras", "Serie");

		this.data.product("Noches de feria", this.publisher)
			.authors(otroAutor)
			.synopsis("Un monster aparece al caer la noche")
			.createdAt(BASE.plusSeconds(80))
			.insert();
		this.data.product("Granja de leyendas", this.publisher)
			.authors(otroAutor)
			.series(serieMonster, 1)
			.synopsis("Historia rural")
			.createdAt(BASE.plusSeconds(70))
			.insert();
		this.data.product("La casa del lago", this.publisher)
			.authors(monsterini)
			.series(otraSerie, 1)
			.createdAt(BASE.plusSeconds(60))
			.insert();
		this.data.product("Little Monsters", this.publisher)
			.authors(otroAutor)
			.createdAt(BASE.plusSeconds(50))
			.insert();
		this.data.product("El pequeño Monster", this.publisher)
			.authors(otroAutor)
			.createdAt(BASE.plusSeconds(40))
			.insert();
		this.data.product("Monster Hunter Stories", this.publisher)
			.authors(otroAutor)
			.createdAt(BASE.plusSeconds(30))
			.insert();
		this.data.product("Monster", this.publisher)
			.authors(otroAutor)
			.createdAt(BASE.plusSeconds(20))
			.insert();
		this.entityManager.clear();

		Page<Product> page = this.service.search(text("monster"), PageRequest.of(0, 20));

		assertThat(page.getTotalElements()).isEqualTo(7);
		assertThat(page.getContent()).extracting(Product::getTitle)
			.containsExactly("Monster", "Monster Hunter Stories", "El pequeño Monster", "Little Monsters",
					"La casa del lago", "Granja de leyendas", "Noches de feria");
	}

	@Test
	@DisplayName("031 US3-1 / FR-009: sin coincidencias normales tolera 1 letra cambiada, omitida o añadida en palabras de 4+ letras")
	void shouldFallbackToSimilarTitlesWhenNormalSearchIsEmpty() {
		this.data.product("Berserk, Vol. 1", this.publisher).createdAt(BASE.plusSeconds(10)).insert();
		this.data.product("Dune", this.publisher).createdAt(BASE.plusSeconds(20)).insert();
		this.data.product("Pokémon", this.publisher).createdAt(BASE.plusSeconds(30)).insert();
		this.data.product("Berserk oculto", this.publisher)
			.status(PublicationStatus.UNPUBLISHED)
			.createdAt(BASE.plusSeconds(40))
			.insert();
		this.entityManager.clear();

		assertThat(this.service.search(text("berserc"), PageRequest.of(0, 20)).getContent())
			.extracting(Product::getTitle)
			.containsExactly("Berserk, Vol. 1");
		assertThat(this.service.search(text("bersek"), PageRequest.of(0, 20)).getContent())
			.extracting(Product::getTitle)
			.containsExactly("Berserk, Vol. 1");
		assertThat(this.service.search(text("berserkk"), PageRequest.of(0, 20)).getContent())
			.extracting(Product::getTitle)
			.containsExactly("Berserk, Vol. 1");
		assertThat(this.service.search(text("rune"), PageRequest.of(0, 20)).getContent())
			.extracting(Product::getTitle)
			.containsExactly("Dune");
		assertThat(this.service.search(text("pokemn"), PageRequest.of(0, 20)).getContent())
			.extracting(Product::getTitle)
			.containsExactly("Pokémon");
		// Transposición (distancia 2) no coincide:
		assertThat(this.service.search(text("pokemno"), PageRequest.of(0, 20)).getContent()).isEmpty();
	}

	@Test
	@DisplayName("031 US3-2 / FR-009: si hay alguna coincidencia normal, no añade títulos parecidos")
	void shouldNotAddSimilarTitlesWhenNormalMatchExists() {
		this.data.product("Berserk, Vol. 1", this.publisher).insert();
		this.data.product("Otros Bers", this.publisher).insert();
		this.entityManager.clear();

		// `bers` coincide normalmente con ambos; `bersero` no, así que `bers` no activa parecidos,
		// mientras que con un título que coincide por sinopsis con `berserc` tampoco se añaden parecidos de título.
		Page<Product> normal = this.service.search(text("bers"), PageRequest.of(0, 20));
		assertThat(normal.getContent()).extracting(Product::getTitle)
			.containsExactlyInAnyOrder("Berserk, Vol. 1", "Otros Bers");

		this.data.product("Reseña especial", this.publisher).synopsis("Menciona berserc aquí").insert();
		this.entityManager.clear();
		Page<Product> withSynopsisMatch = this.service.search(text("berserc"), PageRequest.of(0, 20));
		assertThat(withSynopsisMatch.getContent()).extracting(Product::getTitle)
			.containsExactly("Reseña especial");
	}

	@Test
	@DisplayName("031 US3-3 / FR-009: sin coincidencias ni parecidos devuelve página vacía sin error")
	void shouldReturnEmptyPageWhenNothingMatchesOrResembles() {
		this.data.product("Berserk, Vol. 1", this.publisher).insert();
		this.entityManager.clear();

		Page<Product> page = this.service.search(text("zzqxw"), PageRequest.of(0, 20));

		assertThat(page.getContent()).isEmpty();
		assertThat(page.getTotalElements()).isZero();
	}

	@Test
	@DisplayName("031 FR-009: palabras < 4 letras solo por fragmento; filtros, orden por similitud, desempate y orden explícito en parecidos")
	void shouldApplyFiltersSimilarityOrderTieBreakerAndExplicitSortInFallback() {
		this.data.product("Dune", this.publisher).type(ProductType.LIBRO).price(5000).createdAt(BASE.plusSeconds(10)).insert();
		UUID berserkMoreSimilar = this.data.product("Berserk", this.publisher)
			.type(ProductType.MANGA)
			.price(9000)
			.createdAt(BASE.plusSeconds(10))
			.insert();
		UUID berserkVol = this.data.product("Berserk, Vol. 1", this.publisher)
			.type(ProductType.MANGA)
			.price(4000)
			.createdAt(BASE.plusSeconds(30))
			.insert();
		// Mismo título para empatar exactamente en `similarity` y probar desempate FR-006 en parecidos:
		UUID newer = this.data.product("Berserk Especial", this.publisher)
			.type(ProductType.MANGA)
			.price(7000)
			.createdAt(BASE.plusSeconds(50))
			.insert();
		UUID older = this.data.product("Berserk Especial", this.publisher)
			.type(ProductType.MANGA)
			.price(6000)
			.createdAt(BASE.plusSeconds(20))
			.insert();
		this.entityManager.clear();

		// Palabra de 3 letras (`dne`) no activa Levenshtein para «Dune»; `dun` sí por fragmento:
		assertThat(this.service.search(text("dne"), PageRequest.of(0, 20)).getContent()).isEmpty();
		assertThat(this.service.search(text("dun"), PageRequest.of(0, 20)).getContent())
			.extracting(Product::getTitle)
			.containsExactly("Dune");

		// Filtro por tipo LIBRO excluye mangas parecidos a berserc:
		ProductSearchCriteria libroOnly = new ProductSearchCriteria("berserc", ProductType.LIBRO, null, null, null, null,
				null, null);
		assertThat(this.service.search(libroOnly, PageRequest.of(0, 20)).getContent()).isEmpty();

		// Orden por similitud descendente («Berserk» > «Berserk, Vol. 1» > «Berserk Especial» con desempate FR-006):
		Page<Product> bySim = this.service.search(text("berserc"), PageRequest.of(0, 20));
		assertThat(bySim.getContent()).extracting(Product::getId)
			.containsExactly(berserkMoreSimilar, berserkVol, newer, older);

		// Orden explícito price,asc respetado en parecidos:
		Page<Product> byPrice = this.service.search(text("berserc"),
				PageRequest.of(0, 20, Sort.by(Sort.Order.asc("price"), Sort.Order.asc("id"))));
		assertThat(byPrice.getContent()).extracting(Product::getId)
			.containsExactly(berserkVol, older, newer, berserkMoreSimilar);
	}

	@Test
	@DisplayName("031 FR-008 / FR-009: palabras de 300 chars en título y caracteres especiales de 4+ chars en tolerancia no fallan")
	void shouldHandleLongTitleWordsAndSpecialCharsInToleranceWithoutError() {
		this.data.product("A".repeat(300), this.publisher).insert();
		this.data.product("Berserk", this.publisher).insert();
		this.data.product("%%%!", this.publisher).insert();
		this.entityManager.clear();

		assertThat(this.service.search(text("berserc"), PageRequest.of(0, 20)).getContent())
			.extracting(Product::getTitle)
			.containsExactly("Berserk");
		// Los `%` son literales (no comodines de LIKE) y `catalog_title_resembles` no falla con 4+ símbolos no alfanuméricos:
		assertThat(this.service.search(text("%%%%"), PageRequest.of(0, 20)).getContent()).isEmpty();
		assertThat(this.service.search(text("a&b!|c:"), PageRequest.of(0, 20)).getContent()).isEmpty();
	}

	@Test
	@DisplayName("H16: tolera error de escritura en 4 letras con mínimo de similitud 0.25 y omite respaldo con más de 5 palabras")
	void shouldSupportFourLetterSingleSwapAndSkipFuzzyFallbackBeyondFiveWords() {
		this.data.product("Dune", this.publisher).createdAt(BASE.plusSeconds(10)).insert();
		this.data.product("Berserk Vol Uno Dos Tres", this.publisher).createdAt(BASE.plusSeconds(20)).insert();
		this.data.product("Naruto Vol Uno Dos Tres Cuatro", this.publisher).createdAt(BASE.plusSeconds(30)).insert();
		this.entityManager.flush();
		this.entityManager.clear();

		assertThat(this.service.search(text("dxne"), PageRequest.of(0, 20)).getContent())
			.extracting(Product::getTitle)
			.containsExactly("Dune");
		assertThat(this.service.search(text("berserc vol uno dos tres"), PageRequest.of(0, 20)).getContent())
			.extracting(Product::getTitle)
			.containsExactly("Berserk Vol Uno Dos Tres");

		QueryCounter counter = new QueryCounter(this.entityManagerFactory);
		counter.reset();
		Page<Product> skipped = this.service.search(text("naruo vol uno dos tres cuatro"), PageRequest.of(0, 20));
		assertThat(skipped.getContent()).isEmpty();
		assertThat(counter.count()).isLessThanOrEqualTo(2);
	}

	@Test
	@DisplayName("H16: el prefiltro pg_trgm del respaldo usa Bitmap Index Scan sobre products_title_trgm_idx")
	void shouldUseTrigramIndexPrefilterInFuzzyFallbackExplain() {
		UUID templateId = this.data.product("Shingeki no Kyojin Base", this.publisher).insert();
		this.data.product("Berserk, Vol. 1", this.publisher).insert();
		this.entityManager.flush();
		this.entityManager.clear();

		JdbcClient.create(this.dataSource).sql("""
				INSERT INTO products
				  (id, type, status, title, synopsis, price, isbn, language, page_count,
				   publication_date, cover_url, publisher_id, series_id, volume_number,
				   created_at, updated_at, first_published_at)
				SELECT gen_random_uuid(), type, status, 'Shingeki no Kyojin Vol ' || g, synopsis, price, NULL,
				       language, page_count, publication_date, cover_url, publisher_id, NULL, NULL,
				       created_at, updated_at, first_published_at
				FROM products, generate_series(1, 3000) AS g
				WHERE id = :templateId
				""").param("templateId", templateId).update();

		List<String> plan = this.entityManager.unwrap(Session.class).doReturningWork(connection -> {
			try (var st = connection.createStatement()) {
				st.execute("ANALYZE products");
				st.execute("SET LOCAL pg_trgm.word_similarity_threshold = 0.25");
				st.execute("SET LOCAL enable_seqscan = off");
				try (var rs = st.executeQuery("""
						EXPLAIN SELECT id FROM products
						WHERE status = 'PUBLISHED'
						  AND (
						    catalog_normalize(title) LIKE catalog_normalize('%berserc%') ESCAPE '\\'
						    OR (catalog_trgm_word_match(title, 'berserc') AND catalog_title_resembles(title, 'berserc'))
						  )
						""")) {
					List<String> lines = new ArrayList<>();
					while (rs.next()) {
						lines.add(rs.getString(1));
					}
					return lines;
				}
			}
		});

		assertThat(String.join("\n", plan))
			.contains("Bitmap Index Scan")
			.contains("products_title_trgm_idx");
	}

	@Test
	@DisplayName("US1 Escenario 1 / FR-001: bestSelling ordena por ventas; sin ventas al final por primera publicación")
	void shouldOrderByBestSelling() {
		UUID top = this.data.product("Top", this.publisher).createdAt(BASE).insert();
		UUID mid = this.data.product("Medio", this.publisher).createdAt(BASE.plusSeconds(1)).insert();
		UUID zeroOld = this.data.product("Cero viejo", this.publisher).createdAt(BASE.plusSeconds(2)).insert();
		UUID noRowNew = this.data.product("Sin fila nuevo", this.publisher).createdAt(BASE.plusSeconds(3)).insert();
		this.data.metrics(top, true, 10, 0, 0);
		this.data.metrics(mid, true, 3, 0, 0);
		this.data.metrics(zeroOld, true, 0, 0, 0);
		this.entityManager.clear();

		Page<Product> page = this.service.search(ranked(ProductRanking.BEST_SELLING), PageRequest.of(0, 10));

		assertThat(page.getTotalElements()).isEqualTo(4);
		assertThat(page.getContent()).extracting(Product::getId).containsExactly(top, mid, noRowNew, zeroOld);
	}

	@Test
	@DisplayName("US1 Escenario 3 / FR-002: rating pone antes media 4,5 con 12 reseñas que media 5 con 1; sin reseñas al final")
	void shouldOrderByRatingWithMinimumReviews() {
		UUID solid = this.data.product("Sólido", this.publisher).createdAt(BASE).insert();
		UUID single = this.data.product("Una reseña", this.publisher).createdAt(BASE.plusSeconds(1)).insert();
		UUID none = this.data.product("Sin reseñas", this.publisher).createdAt(BASE.plusSeconds(2)).insert();
		UUID three = this.data.product("Tres reseñas", this.publisher).createdAt(BASE.plusSeconds(3)).insert();
		this.data.metrics(solid, true, 0, 12, 54);
		this.data.metrics(single, true, 0, 1, 5);
		this.data.metrics(three, true, 0, 3, 12);
		this.entityManager.clear();

		Page<Product> page = this.service.search(ranked(ProductRanking.RATING), PageRequest.of(0, 10));

		assertThat(page.getContent()).extracting(Product::getId).containsExactly(solid, three, single, none);
	}

	@Test
	@DisplayName("US1 Escenario 4 / FR-003: publishedFrom/publishedTo son inclusivos y se combinan con el orden")
	void shouldFilterByPublicationRangeInclusive() {
		UUID before = this.data.product("Antes", this.publisher).publicationDate(LocalDate.of(2026, 10, 31)).insert();
		UUID first = this.data.product("Primero", this.publisher).publicationDate(LocalDate.of(2026, 11, 1)).insert();
		UUID last = this.data.product("Último", this.publisher).publicationDate(LocalDate.of(2026, 11, 30)).insert();
		UUID after = this.data.product("Después", this.publisher).publicationDate(LocalDate.of(2026, 12, 1)).insert();
		this.entityManager.clear();

		ProductSearchCriteria month = new ProductSearchCriteria(null, null, null, null, null, null, null, null,
				LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), null, null);
		Page<Product> page = this.service.search(month, PageRequest.of(0, 10, Sort.by("publicationDate", "id")));

		assertThat(page.getContent()).extracting(Product::getId).containsExactly(first, last);
		assertThat(page.getContent()).extracting(Product::getId).doesNotContain(before, after);

		ProductSearchCriteria open = new ProductSearchCriteria(null, null, null, null, null, null, null, null,
				LocalDate.of(2026, 12, 1), null, null, null);
		assertThat(this.service.search(open, PageRequest.of(0, 10)).getContent()).extracting(Product::getId)
			.containsExactly(after);
	}

	@Test
	@DisplayName("US1 Escenario 5 / FR-004: available=true deja solo productos con stock; false no filtra")
	void shouldFilterAvailable() {
		UUID stocked = this.data.product("Con stock", this.publisher).createdAt(BASE).insert();
		UUID empty = this.data.product("Sin stock", this.publisher).createdAt(BASE.plusSeconds(1)).insert();
		UUID noRow = this.data.product("Sin fila", this.publisher).createdAt(BASE.plusSeconds(2)).insert();
		this.data.metrics(stocked, true, 0, 0, 0);
		this.data.metrics(empty, false, 0, 0, 0);
		this.entityManager.clear();

		ProductSearchCriteria onlyAvailable = new ProductSearchCriteria(null, null, null, null, null, null, null,
				null, null, null, true, null);
		ProductSearchCriteria notFiltering = new ProductSearchCriteria(null, null, null, null, null, null, null,
				null, null, null, false, null);

		assertThat(this.service.search(onlyAvailable, PageRequest.of(0, 10)).getContent())
			.extracting(Product::getId)
			.containsExactly(stocked);
		assertThat(this.service.search(notFiltering, PageRequest.of(0, 10)).getContent())
			.extracting(Product::getId)
			.containsExactlyInAnyOrder(stocked, empty, noRow);
	}

	@Test
	@DisplayName("US1 Escenario 6 / FR-011: orden nuevo combinado con texto, género, autor, editorial, serie, tipo, precio y stock")
	void shouldCombineRankingWithAllFilters() {
		UUID action = this.data.genre("Acción");
		UUID author = this.data.author("Oda");
		UUID series = this.data.series("One Piece", "Piratas");
		UUID match = this.data.product("One Piece 1", this.publisher)
			.type(ProductType.MANGA)
			.price(5000)
			.series(series, 1)
			.authors(author)
			.genres(action)
			.insert();
		UUID wrongType = this.data.product("One Piece 2", this.publisher)
			.type(ProductType.LIBRO)
			.price(5000)
			.series(series, 2)
			.authors(author)
			.genres(action)
			.insert();
		this.data.metrics(match, true, 4, 3, 12);
		this.data.metrics(wrongType, true, 9, 3, 15);
		this.entityManager.clear();

		ProductSearchCriteria criteria = new ProductSearchCriteria("one piece", ProductType.MANGA, action, author,
				this.publisher, series, Money.clp(1000), Money.clp(9000), null, null, true,
				ProductRanking.BEST_SELLING);

		assertThat(this.service.search(criteria, PageRequest.of(0, 10)).getContent()).extracting(Product::getId)
			.containsExactly(match);
	}

	@Test
	@DisplayName("US1 / FR-011: los órdenes por métricas paginan de forma estable, sin repetir ni omitir")
	void shouldPageRankedResultsStably() {
		List<UUID> ids = new ArrayList<>();
		for (int i = 0; i < 7; i++) {
			UUID id = this.data.product("Producto " + i, this.publisher).createdAt(BASE.plusSeconds(i)).insert();
			this.data.metrics(id, true, i % 2, 0, 0);
			ids.add(id);
		}
		this.entityManager.clear();

		List<UUID> seen = new ArrayList<>();
		for (int page = 0; page < 3; page++) {
			seen.addAll(this.service.search(ranked(ProductRanking.BEST_SELLING), PageRequest.of(page, 3))
				.getContent()
				.stream()
				.map(Product::getId)
				.toList());
		}

		assertThat(seen).hasSize(7).doesNotHaveDuplicates().containsExactlyInAnyOrderElementsOf(ids);
	}

	private static ProductSearchCriteria ranked(ProductRanking ranking) {
		return new ProductSearchCriteria(null, null, null, null, null, null, null, null, null, null, null, ranking);
	}

	private static ProductSearchCriteria text(String text) {
		return new ProductSearchCriteria(text, null, null, null, null, null, null, null);
	}

}
