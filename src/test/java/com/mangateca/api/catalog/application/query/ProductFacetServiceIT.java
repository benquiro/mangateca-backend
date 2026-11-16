package com.mangateca.api.catalog.application.query;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.domain.ProductSearchCriteria;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;

/** US2 / FR-006, SC-004: recuentos por grupo, cada uno con todos los filtros salvo el propio. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({ TestcontainersConfiguration.class, ProductFacetService.class, ProductQueryService.class })
class ProductFacetServiceIT {

	private static final Instant BASE = Instant.parse("2026-01-01T00:00:00Z");

	@Autowired
	private ProductFacetService facets;

	@Autowired
	private ProductQueryService products;

	@Autowired
	private DataSource dataSource;

	private CatalogTestData data;

	@BeforeEach
	void setUp() {
		this.data = new CatalogTestData(JdbcClient.create(this.dataSource));
		this.data.clear();
	}

	@Test
	@DisplayName("US2 Escenario 2: 7 publicados y 2 no publicados de Shōnen cuentan 7")
	void shouldCountOnlyPublishedProducts() {
		UUID publisher = this.data.publisher("Editorial");
		UUID shonen = this.data.genre("Shōnen");
		for (int i = 0; i < 7; i++) {
			this.data.product("Publicado " + i, publisher).genres(shonen).createdAt(BASE.plusSeconds(i)).insert();
		}
		for (int i = 0; i < 2; i++) {
			this.data.product("Borrador " + i, publisher)
				.genres(shonen)
				.status(PublicationStatus.UNPUBLISHED)
				.createdAt(BASE.plusSeconds(100 + i))
				.insert();
		}

		ProductFacets result = this.facets.facets(ProductSearchCriteria.NONE);

		assertThat(result.total()).isEqualTo(7);
		assertThat(result.genres()).containsExactly(new FacetCount(shonen, "Shōnen", 7));
	}

	@Test
	@DisplayName("US2 Escenario 3: con filtro de editorial, los géneros cuentan dentro de ella y total = totalElements")
	void shouldScopeGroupsToTheActiveFilters() {
		UUID publisherA = this.data.publisher("Editorial A");
		UUID publisherB = this.data.publisher("Editorial B");
		UUID shonen = this.data.genre("Shōnen");
		UUID seinen = this.data.genre("Seinen");
		this.data.product("A1", publisherA).genres(shonen).insert();
		this.data.product("A2", publisherA).genres(shonen, seinen).insert();
		this.data.product("B1", publisherB).genres(seinen).insert();
		ProductSearchCriteria criteria = new ProductSearchCriteria(null, null, null, null, publisherA, null, null,
				null);

		ProductFacets result = this.facets.facets(criteria);

		assertThat(result.genres()).containsExactly(new FacetCount(shonen, "Shōnen", 2),
				new FacetCount(seinen, "Seinen", 1));
		assertThat(result.total()).isEqualTo(this.products.search(criteria, PageRequest.of(0, 20)).getTotalElements());
		assertThat(result.publishers()).containsExactly(new FacetCount(publisherA, "Editorial A", 2),
				new FacetCount(publisherB, "Editorial B", 1));
	}

	@Test
	@DisplayName("US2 Escenario 4: con genreId activo, cada género cuenta como si se eligiera él; el resto, solo dentro")
	void shouldCountActiveGroupIgnoringItsOwnFilter() {
		UUID publisher = this.data.publisher("Editorial");
		UUID otherPublisher = this.data.publisher("Otra");
		UUID shonen = this.data.genre("Shōnen");
		UUID action = this.data.genre("Acción");
		UUID seinen = this.data.genre("Seinen");
		UUID authorA = this.data.author("Autor A");
		UUID authorB = this.data.author("Autor B");
		this.data.product("P1", publisher).genres(shonen, action).authors(authorA).insert();
		this.data.product("P2", publisher).genres(shonen).authors(authorA).insert();
		this.data.product("P3", otherPublisher).genres(seinen).authors(authorB).insert();
		ProductSearchCriteria criteria = new ProductSearchCriteria(null, null, shonen, null, null, null, null, null);

		ProductFacets result = this.facets.facets(criteria);

		assertThat(result.total()).isEqualTo(2);
		assertThat(result.genres()).containsExactly(new FacetCount(shonen, "Shōnen", 2),
				new FacetCount(action, "Acción", 1), new FacetCount(seinen, "Seinen", 1));
		assertThat(result.publishers()).containsExactly(new FacetCount(publisher, "Editorial", 2));
		assertThat(result.authors()).containsExactly(new FacetCount(authorA, "Autor A", 2));
	}

	@Test
	@DisplayName("US2 / SC-004: los grupos sin publicados no aparecen y cada recuento coincide con el listado")
	void shouldMatchListingCountsForEveryOption() {
		UUID publisher = this.data.publisher("Editorial");
		UUID series = this.data.series("Serie", "Descripción");
		UUID genre = this.data.genre("Shōnen");
		UUID hiddenGenre = this.data.genre("Solo borradores");
		this.data.product("V1", publisher).series(series, 1).genres(genre).insert();
		this.data.product("V2", publisher).series(series, 2).genres(genre).insert();
		this.data.product("Borrador", publisher)
			.genres(hiddenGenre)
			.status(PublicationStatus.UNPUBLISHED)
			.insert();

		ProductFacets result = this.facets.facets(ProductSearchCriteria.NONE);

		assertThat(result.genres()).extracting(FacetCount::id).doesNotContain(hiddenGenre);
		for (FacetCount option : result.series()) {
			ProductSearchCriteria one = new ProductSearchCriteria(null, null, null, null, null, option.id(), null,
					null);
			assertThat(this.products.search(one, PageRequest.of(0, 20)).getTotalElements()).isEqualTo(option.count());
		}
	}

	@Test
	@DisplayName("US2 / IV: con 55 autores publicados trae 50 por count DESC, name, id; el activo fuera ocupa el último puesto")
	void shouldCapGroupAtFiftyKeepingTheActiveOption() {
		UUID publisher = this.data.publisher("Editorial");
		List<UUID> authors = new ArrayList<>();
		for (int i = 0; i < 55; i++) {
			UUID author = this.data.author(String.format("Autor %02d", i));
			authors.add(author);
			this.data.product("Producto " + i, publisher).authors(author).insert();
		}

		ProductFacets unfiltered = this.facets.facets(ProductSearchCriteria.NONE);

		assertThat(unfiltered.authors()).hasSize(50);
		assertThat(unfiltered.authors()).extracting(FacetCount::name)
			.containsExactlyElementsOf(authors.stream()
				.limit(50)
				.map(id -> String.format("Autor %02d", authors.indexOf(id)))
				.toList());

		UUID outside = authors.get(54);
		ProductSearchCriteria active = new ProductSearchCriteria(null, null, null, outside, null, null, null, null);
		ProductFacets filtered = this.facets.facets(active);

		assertThat(filtered.authors()).hasSize(50);
		assertThat(filtered.authors().getLast()).isEqualTo(new FacetCount(outside, "Autor 54", 1));
		assertThat(filtered.total()).isEqualTo(1);
	}

}
