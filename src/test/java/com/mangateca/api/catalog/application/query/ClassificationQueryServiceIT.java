package com.mangateca.api.catalog.application.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import javax.sql.DataSource;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.application.CatalogNotFoundException;
import com.mangateca.api.catalog.domain.ProductType;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.domain.Series;
import com.mangateca.api.catalog.domain.SeriesSearchCriteria;
import com.mangateca.api.catalog.support.CatalogTestData;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({ TestcontainersConfiguration.class, ClassificationQueryService.class })
class ClassificationQueryServiceIT {

	@Autowired
	private ClassificationQueryService service;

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

	@Test
	@DisplayName("US4 Escenario 1 / FR-011, FR-014: seriesDetail devuelve nombre y descripción")
	void shouldReturnNameAndDescriptionOfSeriesWithPublishedVolume() {
		UUID id = this.data.series("Dragon Ball", "Historia de Goku");
		this.data.product("Dragon Ball 1", this.publisher).series(id, 1).insert();
		this.data.product("Dragon Ball 2", this.publisher)
			.series(id, 2)
			.status(PublicationStatus.UNPUBLISHED)
			.insert();
		this.entityManager.clear();

		Series series = this.service.seriesDetail(id);

		assertThat(series.getId()).isEqualTo(id);
		assertThat(series.getName()).isEqualTo("Dragon Ball");
		assertThat(series.getDescription()).isEqualTo("Historia de Goku");
	}

	@Test
	@DisplayName("US4 Escenario 3 / FR-011: serie inexistente lanza CatalogNotFoundException")
	void shouldThrowNotFoundWhenSeriesDoesNotExist() {
		Throwable thrown = catchThrowable(() -> this.service.seriesDetail(UUID.randomUUID()));

		assertThat(thrown).isInstanceOf(CatalogNotFoundException.class);
	}

	@Test
	@DisplayName("US4 Escenario 3 / FR-011, FR-014: serie sin volúmenes publicados lanza CatalogNotFoundException")
	void shouldThrowNotFoundWhenSeriesHasNoPublishedVolumes() {
		UUID id = this.data.series("Serie Vacía", "Descripción");
		this.data.product("Borrador", this.publisher).series(id, 1).status(PublicationStatus.UNPUBLISHED).insert();
		this.entityManager.clear();

		Throwable thrown = catchThrowable(() -> this.service.seriesDetail(id));

		assertThat(thrown).isInstanceOf(CatalogNotFoundException.class);
	}

	@Test
	@DisplayName("035 S1 (#1): seriesViewDetail agrega type, genres, authors, publisher, volumeCount, coverUrl del primer tomo y nextVolume")
	void shouldAggregateSeriesMetadataFromPublishedVolumes() {
		UUID id = this.data.series("Berserk", "Fantasía oscura");
		UUID author1 = this.data.author("Kentaro Miura");
		UUID author2 = this.data.author("Studio Gaga");
		UUID genre1 = this.data.genre("Acción");
		UUID genre2 = this.data.genre("Fantasía");
		this.data.product("Berserk 2", this.publisher)
			.type(ProductType.MANGA)
			.series(id, 2)
			.authors(author1, author2)
			.genres(genre2)
			.coverUrl("https://covers.example/berserk-2.jpg")
			.publicationDate(LocalDate.of(2026, 12, 15))
			.insert();
		this.data.product("Berserk 1", this.publisher)
			.type(ProductType.MANGA)
			.series(id, 1)
			.authors(author1)
			.genres(genre1)
			.coverUrl("https://covers.example/berserk-1.jpg")
			.publicationDate(LocalDate.of(2020, 1, 10))
			.insert();
		this.data.product("Berserk 3 Borrador", this.publisher)
			.type(ProductType.MANGA)
			.series(id, 3)
			.status(PublicationStatus.DRAFT)
			.publicationDate(LocalDate.of(2026, 11, 20))
			.insert();
		this.entityManager.clear();

		SeriesView view = this.service.seriesViewDetail(id);

		assertThat(view.id()).isEqualTo(id);
		assertThat(view.type()).isEqualTo(ProductType.MANGA);
		assertThat(view.publisher()).isEqualTo(new NamedView(this.publisher, "Editorial Test"));
		assertThat(view.coverUrl()).isEqualTo("https://covers.example/berserk-1.jpg");
		assertThat(view.volumeCount()).isEqualTo(2L);
		assertThat(view.authors()).extracting(NamedView::name).containsExactly("Kentaro Miura", "Studio Gaga");
		assertThat(view.genres()).extracting(NamedView::name).containsExactly("Acción", "Fantasía");
		SeriesView.VolumeRelease next = view.nextVolume(LocalDate.of(2026, 11, 16));
		assertThat(next).isNotNull();
		assertThat(next.volumeNumber()).isEqualTo(2);
		assertThat(next.publicationDate()).isEqualTo(LocalDate.of(2026, 12, 15));
		assertThat(next.productId()).as("tomo anunciado: id de su producto").isNotNull();
	}

	@Test
	@DisplayName("035 S1 (#2): listSeriesViews filtra por type, genreId, authorId, publisherId y q sin distinguir tildes ni mayúsculas")
	void shouldFilterSeriesByTypeGenreAuthorPublisherAndQuery() {
		UUID otherPublisher = this.data.publisher("Otra Editorial");
		UUID authorA = this.data.author("Akira Toriyama");
		UUID authorB = this.data.author("Katsuhiro Otomo");
		UUID genreA = this.data.genre("Aventura");
		UUID genreB = this.data.genre("Ciencia Ficción");
		UUID s1 = this.data.series("Dragon Ball Épico", "Goku");
		UUID s2 = this.data.series("Akira", "Neo-Tokio");
		this.data.product("DB 1", this.publisher)
			.type(ProductType.MANGA)
			.series(s1, 1)
			.authors(authorA)
			.genres(genreA)
			.insert();
		this.data.product("Akira 1", otherPublisher)
			.type(ProductType.COMIC)
			.series(s2, 1)
			.authors(authorB)
			.genres(genreB)
			.insert();
		this.entityManager.clear();

		Page<SeriesView> byType = this.service.listSeriesViews(
				new SeriesSearchCriteria(null, ProductType.COMIC, null, null, null), PageRequest.of(0, 20));
		assertThat(byType.getContent()).extracting(SeriesView::id).containsExactly(s2);

		Page<SeriesView> byGenre = this.service.listSeriesViews(
				new SeriesSearchCriteria(null, null, genreA, null, null), PageRequest.of(0, 20));
		assertThat(byGenre.getContent()).extracting(SeriesView::id).containsExactly(s1);

		Page<SeriesView> byAuthor = this.service.listSeriesViews(
				new SeriesSearchCriteria(null, null, null, authorB, null), PageRequest.of(0, 20));
		assertThat(byAuthor.getContent()).extracting(SeriesView::id).containsExactly(s2);

		Page<SeriesView> byPublisher = this.service.listSeriesViews(
				new SeriesSearchCriteria(null, null, null, null, this.publisher), PageRequest.of(0, 20));
		assertThat(byPublisher.getContent()).extracting(SeriesView::id).containsExactly(s1);

		Page<SeriesView> byQuery = this.service.listSeriesViews(
				new SeriesSearchCriteria("epico", null, null, null, null), PageRequest.of(0, 20));
		assertThat(byQuery.getContent()).extracting(SeriesView::id).containsExactly(s1);
	}

}
