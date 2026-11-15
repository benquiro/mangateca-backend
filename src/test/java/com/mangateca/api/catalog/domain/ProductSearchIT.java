package com.mangateca.api.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;

import com.mangateca.api.catalog.Money;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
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
import com.mangateca.api.catalog.support.CatalogTestData;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration.class)
class ProductSearchIT {

	private static final String ISBN = "9784088820118";

	private static final String OTHER_ISBN = "9780306406157";

	@Autowired
	private ProductRepository repository;

	@Autowired
	private EntityManager entityManager;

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

	private Page<Product> search(ProductSearchCriteria criteria) {
		return search(criteria, PageRequest.of(0, 20, Sort.by("title")));
	}

	private Page<Product> search(ProductSearchCriteria criteria, Pageable pageable) {
		this.entityManager.clear();
		return this.repository.findAll(ProductSpecifications.from(criteria), pageable);
	}

	private static ProductSearchCriteria text(String text) {
		return new ProductSearchCriteria(text, null, null, null, null, null, null, null);
	}

	@ParameterizedTest
	@ValueSource(strings = { "dragon", "DRAGON", "drag" })
	@DisplayName("US2 Escenario 1 / FR-005: «Dragón» se encuentra sin tildes, sin mayúsculas y por parcial")
	void shouldFindTitleIgnoringAccentsCaseAndPartialMatch(String term) {
		this.data.product("Dragón Ball", this.publisher).insert();
		this.data.product("Naruto", this.publisher).insert();
		this.data.product("Dragón oculto", this.publisher).status(PublicationStatus.UNPUBLISHED).insert();

		Page<Product> page = search(text(term));

		assertThat(page.getContent()).extracting(Product::getTitle).containsExactly("Dragón Ball");
		assertThat(page.getTotalElements()).isEqualTo(1);
	}

	@Test
	@DisplayName("US2 Escenario 2 / FR-005: el autor «Akira Toriyama» se encuentra con «toriyama»")
	void shouldFindProductByAuthorName() {
		UUID toriyama = this.data.author("Akira Toriyama");
		this.data.product("Dr. Slump", this.publisher).authors(toriyama).insert();
		this.data.product("Naruto", this.publisher).authors(this.data.author("Masashi Kishimoto")).insert();
		this.data.product("Sand Land oculto", this.publisher)
			.authors(toriyama)
			.status(PublicationStatus.UNPUBLISHED)
			.insert();

		Page<Product> page = search(text("toriyama"));

		assertThat(page.getContent()).extracting(Product::getTitle).containsExactly("Dr. Slump");
		assertThat(page.getTotalElements()).isEqualTo(1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "dragon toriyama", "toriyama dragon" })
	@DisplayName("US2 Escenario 2 / FR-005: varias palabras exigen todas, en cualquier orden")
	void shouldRequireAllWordsInAnyOrder(String term) {
		UUID toriyama = this.data.author("Akira Toriyama");
		this.data.product("Dragón Ball", this.publisher).authors(toriyama).insert();
		this.data.product("Dragón Quest", this.publisher).authors(this.data.author("Yuji Horii")).insert();
		this.data.product("Dr. Slump", this.publisher).authors(toriyama).insert();
		this.data.product("Dragón Ball oculto", this.publisher)
			.authors(toriyama)
			.status(PublicationStatus.UNPUBLISHED)
			.insert();

		Page<Product> page = search(text(term));

		assertThat(page.getContent()).extracting(Product::getTitle).containsExactly("Dragón Ball");
		assertThat(page.getTotalElements()).isEqualTo(1);
	}

	@Test
	@DisplayName("FR-007: un producto con dos autores que coinciden aparece una sola vez y cuenta una vez")
	void shouldNotDuplicateProductWhenSeveralAuthorsMatch() {
		UUID first = this.data.author("Akira Toriyama");
		UUID second = this.data.author("Toriyama Junior");
		this.data.product("Dragón Ball", this.publisher).authors(first, second).insert();
		this.data.product("Naruto", this.publisher).insert();

		Page<Product> page = search(text("toriyama"));

		assertThat(page.getContent()).extracting(Product::getTitle).containsExactly("Dragón Ball");
		assertThat(page.getTotalElements()).isEqualTo(1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "978-4-08-882011-8", "9784088820118" })
	@DisplayName("US2 Escenario 3 / FR-005: el ISBN con y sin guiones devuelve exactamente ese producto")
	void shouldFindExactlyProductByIsbnWithOrWithoutHyphens(String term) {
		this.data.product("Dragón Ball", this.publisher).isbn(ISBN).insert();
		this.data.product("Naruto", this.publisher).isbn(OTHER_ISBN).insert();
		this.data.product("Bleach", this.publisher).insert();
		this.data.product("Dragón Ball oculto", this.publisher)
			.isbn("9781234567897")
			.status(PublicationStatus.UNPUBLISHED)
			.insert();

		Page<Product> page = search(text(term));

		assertThat(page.getContent()).extracting(Product::getTitle).containsExactly("Dragón Ball");
		assertThat(page.getTotalElements()).isEqualTo(1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "978-4-08-882011-9", "9784088820119", "0-306-40615-3", "0306406153" })
	@DisplayName("US2 / FR-005 / research R1: texto con forma de ISBN y dígito verificador inválido no coincide y no falla")
	void shouldReturnEmptyPageForIsbnShapedTextWithInvalidCheckDigit(String term) {
		this.data.product("Dragón Ball", this.publisher).isbn(ISBN).insert();
		this.data.product("Naruto", this.publisher).isbn(OTHER_ISBN).insert();

		Page<Product> page = search(text(term));

		assertThat(page.getContent()).isEmpty();
		assertThat(page.getTotalElements()).isZero();
	}

	@Test
	@DisplayName("US2 Escenario 3 / FR-020: un ISBN de un producto no publicado no lo hace visible")
	void shouldNotFindUnpublishedProductByIsbn() {
		this.data.product("Oculto", this.publisher).isbn(ISBN).status(PublicationStatus.UNPUBLISHED).insert();

		Page<Product> page = search(text(ISBN));

		assertThat(page.getContent()).isEmpty();
		assertThat(page.getTotalElements()).isZero();
	}

	@Test
	@DisplayName("US2 Escenario 4 / FR-006: tipo + género + precio inclusivo devuelve solo los que cumplen las tres")
	void shouldApplyTypeGenreAndInclusivePriceRange() {
		UUID action = this.data.genre("Acción");
		UUID drama = this.data.genre("Drama");
		this.data.product("En el mínimo", this.publisher).type(ProductType.MANGA).genres(action).price(5000).insert();
		this.data.product("En el máximo", this.publisher).type(ProductType.MANGA).genres(action).price(10000).insert();
		this.data.product("En medio", this.publisher)
			.type(ProductType.MANGA)
			.genres(action, drama)
			.price(7000)
			.insert();
		this.data.product("Bajo el mínimo", this.publisher).type(ProductType.MANGA).genres(action).price(4999).insert();
		this.data.product("Sobre el máximo", this.publisher)
			.type(ProductType.MANGA)
			.genres(action)
			.price(10001)
			.insert();
		this.data.product("Otro género", this.publisher).type(ProductType.MANGA).genres(drama).price(7000).insert();
		this.data.product("Otro tipo", this.publisher).type(ProductType.COMIC).genres(action).price(7000).insert();
		this.data.product("No publicado", this.publisher)
			.type(ProductType.MANGA)
			.genres(action)
			.price(7000)
			.status(PublicationStatus.UNPUBLISHED)
			.insert();

		Page<Product> page = search(new ProductSearchCriteria(null, ProductType.MANGA, action, null, null, null,
				Money.clp(5000), Money.clp(10000)));

		assertThat(page.getContent()).extracting(Product::getTitle)
			.containsExactlyInAnyOrder("En el mínimo", "En el máximo", "En medio");
		assertThat(page.getTotalElements()).isEqualTo(3);
	}

	@Test
	@DisplayName("US2 Escenario 5 / FR-007: búsqueda + filtros + price desc + página 1 es la segunda página correcta")
	void shouldReturnSecondPageOfFilteredSearchOrderedByPriceDesc() {
		UUID action = this.data.genre("Acción");
		UUID toriyama = this.data.author("Akira Toriyama");
		UUID other = this.data.author("Toriyama Junior");
		for (int i = 1; i <= 5; i++) {
			this.data.product("Dragón " + i, this.publisher)
				.authors(toriyama, other)
				.genres(action)
				.price(1000L * i)
				.insert();
		}
		this.data.product("Dragón sin género", this.publisher).authors(toriyama).price(9000).insert();
		this.data.product("Dragón oculto", this.publisher)
			.authors(toriyama)
			.genres(action)
			.price(8000)
			.status(PublicationStatus.UNPUBLISHED)
			.insert();
		ProductSearchCriteria criteria = new ProductSearchCriteria("dragon toriyama", ProductType.MANGA, action, null,
				null, null, null, null);

		Page<Product> page = search(criteria, PageRequest.of(1, 2, Sort.by(Sort.Order.desc("price"))));

		assertThat(page.getContent()).extracting(Product::getTitle).containsExactly("Dragón 3", "Dragón 2");
		assertThat(page.getTotalElements()).isEqualTo(5);
		assertThat(page.getTotalPages()).isEqualTo(3);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "%|100% Real", "_|a_b", "a_b|a_b", "\\|Ruta\\Manga" })
	@DisplayName("FR-005: los caracteres %, _ y \\ del texto de búsqueda se tratan como literales en el LIKE")
	void shouldTreatLikeWildcardsAsLiterals(String term, String expectedTitle) {
		this.data.product("100% Real", this.publisher).insert();
		this.data.product("1000 Real", this.publisher).insert();
		this.data.product("a_b", this.publisher).insert();
		this.data.product("axb", this.publisher).insert();
		this.data.product("Ruta\\Manga", this.publisher).insert();
		this.data.product("Naruto", this.publisher).insert();

		Page<Product> page = search(text(term));

		assertThat(page.getContent()).extracting(Product::getTitle).containsExactly(expectedTitle);
		assertThat(page.getTotalElements()).isEqualTo(1);
	}

	@Test
	@DisplayName("US2 Escenario 7 / FR-005: texto sin coincidencias devuelve página vacía con totalElements 0")
	void shouldReturnEmptyPageWhenNothingMatches() {
		this.data.product("Dragón Ball", this.publisher).authors(this.data.author("Akira Toriyama")).insert();

		Page<Product> page = search(text("zzzxyz"));

		assertThat(page.getContent()).isEmpty();
		assertThat(page.getTotalElements()).isZero();
	}

	@Test
	@DisplayName("031 US2-1 / FR-002: palabra distintiva solo en la sinopsis encuentra el producto")
	void shouldFindProductWhenWordAppearsOnlyInSynopsis() {
		this.data.product("Mar abierto", this.publisher)
			.synopsis("Una historia de piratas en alta mar")
			.insert();
		this.data.product("Tierra firme", this.publisher)
			.synopsis("Aventuras en la montaña")
			.insert();
		this.data.product("Mar oculto", this.publisher)
			.synopsis("Piratas del otro lado")
			.status(PublicationStatus.UNPUBLISHED)
			.insert();

		Page<Product> page = search(text("piratas"));

		assertThat(page.getContent()).extracting(Product::getTitle).containsExactly("Mar abierto");
		assertThat(page.getTotalElements()).isEqualTo(1);
	}

	@Test
	@DisplayName("031 US2-2 / FR-002: la sinopsis solo coincide por palabra completa, sin distinguir mayúsculas ni tildes")
	void shouldMatchSynopsisOnlyByWholeWordIgnoringCaseAndAccents() {
		this.data.product("Alborada", this.publisher)
			.synopsis("Mañana saldrá el sol sobre el puerto")
			.insert();
		this.data.product("Héroes", this.publisher)
			.synopsis("Las aventuras de los X-Men en Tokio")
			.insert();
		this.data.product("Crónicas", this.publisher)
			.synopsis("Un relato épico con acentos y ñandú")
			.insert();

		assertThat(search(text("ana")).getContent()).isEmpty();
		assertThat(search(text("manana")).getContent()).extracting(Product::getTitle).containsExactly("Alborada");
		assertThat(search(text("x-men")).getContent()).extracting(Product::getTitle).containsExactly("Héroes");
		assertThat(search(text("nandu")).getContent()).extracting(Product::getTitle).containsExactly("Crónicas");
	}

	@Test
	@DisplayName("031 US2-3 / FR-002: volumen cuya serie contiene la búsqueda aparece aunque el título no la mencione")
	void shouldFindVolumeBySeriesNameFragment() {
		UUID dragonBall = this.data.series("Dragon Ball", "Serie clásica");
		this.data.product("La saga de Freezer", this.publisher).series(dragonBall, 1).insert();
		this.data.product("Volumen oculto", this.publisher)
			.series(dragonBall, 2)
			.status(PublicationStatus.UNPUBLISHED)
			.insert();
		this.data.product("Otro título", this.publisher).insert();

		Page<Product> page = search(text("dragon ball"));

		assertThat(page.getContent()).extracting(Product::getTitle).containsExactly("La saga de Freezer");
		assertThat(page.getTotalElements()).isEqualTo(1);
	}

	@Test
	@DisplayName("031 FR-002: palabras en campos distintos (una en título, otra en sinopsis o serie) coinciden")
	void shouldMatchWordsAcrossDifferentFields() {
		UUID serie = this.data.series("Crónicas Estelares", "Desc");
		this.data.product("Viaje", this.publisher)
			.series(serie, 1)
			.synopsis("Una historia de piratas")
			.insert();

		assertThat(search(text("viaje piratas")).getContent()).extracting(Product::getTitle).containsExactly("Viaje");
		assertThat(search(text("estelar piratas")).getContent()).extracting(Product::getTitle).containsExactly("Viaje");
	}

	@Test
	@DisplayName("031 Edge Cases / FR-001: palabras comunes de, la, a coinciden en sinopsis y título sin perder resultados")
	void shouldKeepCommonStopWordsWorking() {
		this.data.product("Libro uno", this.publisher).synopsis("La historia de a bordo").insert();

		for (String word : List.of("de", "la", "a")) {
			assertThat(search(text(word)).getContent()).extracting(Product::getTitle).containsExactly("Libro uno");
		}
	}

	@Test
	@DisplayName("031 FR-008 / SC-005: caracteres especiales y texto de 100 caracteres se tratan como literal sin error")
	void shouldHandleSpecialCharactersAnd100CharQueryWithoutError() {
		this.data.product("Título neutro", this.publisher)
			.synopsis("Incluye símbolos % _ \\ \" ' & | ! : en texto")
			.insert();
		this.data.product("Especial %_\\\"'&|!:", this.publisher).insert();

		for (String special : List.of("%", "_", "\\", "\"", "'", "&", "|", "!", ":")) {
			Page<Product> page = search(text(special));
			assertThat(page.getContent()).extracting(Product::getTitle).contains("Especial %_\\\"'&|!:");
		}
		assertThat(search(text("a & b | !c :*")).getContent()).isEmpty();
		String hundredChars = "a".repeat(100);
		assertThat(search(text(hundredChars)).getContent()).isEmpty();
	}

}
