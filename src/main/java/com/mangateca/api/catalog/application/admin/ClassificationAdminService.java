package com.mangateca.api.catalog.application.admin;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mangateca.api.catalog.application.CatalogCache;
import com.mangateca.api.catalog.application.CatalogNotFoundException;
import com.mangateca.api.catalog.application.query.SeriesView;
import com.mangateca.api.catalog.domain.Author;
import com.mangateca.api.catalog.domain.AuthorRepository;
import com.mangateca.api.catalog.domain.Genre;
import com.mangateca.api.catalog.domain.GenreRepository;
import com.mangateca.api.catalog.domain.Product;
import com.mangateca.api.catalog.domain.ProductRepository;
import com.mangateca.api.catalog.domain.ProductRepository.IdCount;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.domain.Publisher;
import com.mangateca.api.catalog.domain.PublisherRepository;
import com.mangateca.api.catalog.domain.Series;
import com.mangateca.api.catalog.domain.SeriesRepository;
import com.mangateca.api.catalog.domain.SeriesSpecifications;

/** Gestión administrativa de autores, editoriales, géneros y series. */
@Service
@Transactional
@PreAuthorize("hasRole('ADMIN')")
public class ClassificationAdminService {

	private static final Set<String> NAME_UNIQUE_INDEXES = Set.of("genres_name_normalized_uk",
			"publishers_name_normalized_uk", "series_name_normalized_uk");

	private static final Set<String> IN_USE_FOREIGN_KEYS = Set.of("products_publisher_id_fkey",
			"products_series_id_fkey", "product_authors_author_id_fkey", "product_genres_genre_id_fkey");

	private final AuthorRepository authorRepository;

	private final PublisherRepository publisherRepository;

	private final GenreRepository genreRepository;

	private final SeriesRepository seriesRepository;

	private final ProductRepository productRepository;

	private final CatalogCache catalogCache;

	public ClassificationAdminService(AuthorRepository authorRepository, PublisherRepository publisherRepository,
			GenreRepository genreRepository, SeriesRepository seriesRepository, ProductRepository productRepository,
			CatalogCache catalogCache) {
		this.catalogCache = catalogCache;
		this.authorRepository = authorRepository;
		this.publisherRepository = publisherRepository;
		this.genreRepository = genreRepository;
		this.seriesRepository = seriesRepository;
		this.productRepository = productRepository;
	}

	public record AdminClassificationView(UUID id, String name, long productCount, @Nullable String biography,
			@Nullable String description, @Nullable String imageUrl) {

		/** Vista sin perfil (géneros): biografía, descripción e imagen quedan nulas. */
		public AdminClassificationView(UUID id, String name, long productCount) {
			this(id, name, productCount, null, null, null);
		}

	}

	public record AdminSeriesView(SeriesView series, long productCount) {
	}

	// Autores (sin unicidad de nombre)

	@Transactional(readOnly = true)
	public Page<Author> listAuthors(Pageable pageable) {
		return authorRepository.findAll(fixedOrder(pageable));
	}

	@Transactional(readOnly = true)
	public Page<AdminClassificationView> listAuthorViews(@Nullable String q, Pageable pageable) {
		Page<Author> page = (q == null || q.isBlank()) ? authorRepository.findAll(fixedOrder(pageable))
				: authorRepository.findAll(SeriesSpecifications.nameContains(q), fixedOrder(pageable));
		Map<UUID, Long> counts = toCountMap(page.getContent().stream().map(Author::getId).toList(),
				productRepository::countByAuthorIds);
		return page.map(a -> new AdminClassificationView(a.getId(), a.getName(), counts.getOrDefault(a.getId(), 0L),
				a.getBiography(), null, a.getImageUrl()));
	}

	@Transactional(readOnly = true)
	public Author getAuthor(UUID id) {
		return authorRepository.findById(id).orElseThrow(CatalogNotFoundException::new);
	}

	@Transactional(readOnly = true)
	public AdminClassificationView getAuthorView(UUID id) {
		Author author = getAuthor(id);
		long count = toCountMap(List.of(id), productRepository::countByAuthorIds).getOrDefault(id, 0L);
		return new AdminClassificationView(author.getId(), author.getName(), count, author.getBiography(), null,
				author.getImageUrl());
	}

	public Author createAuthor(String name) {
		// Dentro de la transaccion: el incremento ocurre tras el commit y se omite si se revierte (FR-003, FR-004).
		catalogCache.invalidateAfterCommit();
		return saveAuthor(Author.create(name));
	}

	public Author renameAuthor(UUID id, String name) {
		// Dentro de la transaccion: el incremento ocurre tras el commit y se omite si se revierte (FR-003, FR-004).
		catalogCache.invalidateAfterCommit();
		Author author = getAuthor(id);
		author.rename(name);
		return saveAuthor(author);
	}

	public AdminClassificationView renameAuthorView(UUID id, String name) {
		Author author = renameAuthor(id, name);
		long count = toCountMap(List.of(id), productRepository::countByAuthorIds).getOrDefault(id, 0L);
		return new AdminClassificationView(author.getId(), author.getName(), count, author.getBiography(), null,
				author.getImageUrl());
	}

	public void deleteAuthor(UUID id) {
		// Dentro de la transaccion: el incremento ocurre tras el commit y se omite si se revierte (FR-003, FR-004).
		catalogCache.invalidateAfterCommit();
		Author author = getAuthor(id);
		if (productRepository.existsByAuthorsId(id)) {
			throw new ClassificationInUseException();
		}
		deleteFlushing(() -> authorRepository.delete(author));
	}

	// Editoriales

	@Transactional(readOnly = true)
	public Page<Publisher> listPublishers(Pageable pageable) {
		return publisherRepository.findAll(fixedOrder(pageable));
	}

	@Transactional(readOnly = true)
	public Page<AdminClassificationView> listPublisherViews(@Nullable String q, Pageable pageable) {
		Page<Publisher> page = (q == null || q.isBlank()) ? publisherRepository.findAll(fixedOrder(pageable))
				: publisherRepository.findAll(SeriesSpecifications.nameContains(q), fixedOrder(pageable));
		Map<UUID, Long> counts = toCountMap(page.getContent().stream().map(Publisher::getId).toList(),
				productRepository::countByPublisherIds);
		return page.map(p -> new AdminClassificationView(p.getId(), p.getName(), counts.getOrDefault(p.getId(), 0L), null,
				p.getDescription(), p.getImageUrl()));
	}

	@Transactional(readOnly = true)
	public Publisher getPublisher(UUID id) {
		return publisherRepository.findById(id).orElseThrow(CatalogNotFoundException::new);
	}

	@Transactional(readOnly = true)
	public AdminClassificationView getPublisherView(UUID id) {
		Publisher publisher = getPublisher(id);
		long count = toCountMap(List.of(id), productRepository::countByPublisherIds).getOrDefault(id, 0L);
		return new AdminClassificationView(publisher.getId(), publisher.getName(), count, null,
				publisher.getDescription(), publisher.getImageUrl());
	}

	public Publisher createPublisher(String name) {
		// Dentro de la transaccion: el incremento ocurre tras el commit y se omite si se revierte (FR-003, FR-004).
		catalogCache.invalidateAfterCommit();
		Publisher publisher = Publisher.create(name);
		requireFreeName(publisherRepository.existsByNormalizedName(publisher.getName(), publisher.getId()));
		return savePublisher(publisher);
	}

	public Publisher renamePublisher(UUID id, String name) {
		// Dentro de la transaccion: el incremento ocurre tras el commit y se omite si se revierte (FR-003, FR-004).
		catalogCache.invalidateAfterCommit();
		Publisher publisher = getPublisher(id);
		requireFreeName(publisherRepository.existsByNormalizedName(stripped(name), id));
		publisher.rename(name);
		return savePublisher(publisher);
	}

	public AdminClassificationView renamePublisherView(UUID id, String name) {
		Publisher publisher = renamePublisher(id, name);
		long count = toCountMap(List.of(id), productRepository::countByPublisherIds).getOrDefault(id, 0L);
		return new AdminClassificationView(publisher.getId(), publisher.getName(), count, null,
				publisher.getDescription(), publisher.getImageUrl());
	}

	public void deletePublisher(UUID id) {
		// Dentro de la transaccion: el incremento ocurre tras el commit y se omite si se revierte (FR-003, FR-004).
		catalogCache.invalidateAfterCommit();
		Publisher publisher = getPublisher(id);
		if (productRepository.existsByPublisherId(id)) {
			throw new ClassificationInUseException();
		}
		deleteFlushing(() -> publisherRepository.delete(publisher));
	}

	// Géneros

	@Transactional(readOnly = true)
	public Page<Genre> listGenres(Pageable pageable) {
		return genreRepository.findAll(fixedOrder(pageable));
	}

	@Transactional(readOnly = true)
	public Page<AdminClassificationView> listGenreViews(@Nullable String q, Pageable pageable) {
		Page<Genre> page = (q == null || q.isBlank()) ? genreRepository.findAll(fixedOrder(pageable))
				: genreRepository.findAll(SeriesSpecifications.nameContains(q), fixedOrder(pageable));
		Map<UUID, Long> counts = toCountMap(page.getContent().stream().map(Genre::getId).toList(),
				productRepository::countByGenreIds);
		return page.map(g -> new AdminClassificationView(g.getId(), g.getName(), counts.getOrDefault(g.getId(), 0L)));
	}

	@Transactional(readOnly = true)
	public Genre getGenre(UUID id) {
		return genreRepository.findById(id).orElseThrow(CatalogNotFoundException::new);
	}

	@Transactional(readOnly = true)
	public AdminClassificationView getGenreView(UUID id) {
		Genre genre = getGenre(id);
		long count = toCountMap(List.of(id), productRepository::countByGenreIds).getOrDefault(id, 0L);
		return new AdminClassificationView(genre.getId(), genre.getName(), count);
	}

	public Genre createGenre(String name) {
		// Dentro de la transaccion: el incremento ocurre tras el commit y se omite si se revierte (FR-003, FR-004).
		catalogCache.invalidateAfterCommit();
		Genre genre = Genre.create(name);
		requireFreeName(genreRepository.existsByNormalizedName(genre.getName(), genre.getId()));
		return saveGenre(genre);
	}

	public Genre renameGenre(UUID id, String name) {
		// Dentro de la transaccion: el incremento ocurre tras el commit y se omite si se revierte (FR-003, FR-004).
		catalogCache.invalidateAfterCommit();
		Genre genre = getGenre(id);
		requireFreeName(genreRepository.existsByNormalizedName(stripped(name), id));
		genre.rename(name);
		return saveGenre(genre);
	}

	public AdminClassificationView renameGenreView(UUID id, String name) {
		Genre genre = renameGenre(id, name);
		long count = toCountMap(List.of(id), productRepository::countByGenreIds).getOrDefault(id, 0L);
		return new AdminClassificationView(genre.getId(), genre.getName(), count);
	}

	public void deleteGenre(UUID id) {
		// Dentro de la transaccion: el incremento ocurre tras el commit y se omite si se revierte (FR-003, FR-004).
		catalogCache.invalidateAfterCommit();
		Genre genre = getGenre(id);
		if (productRepository.existsByGenresId(id)) {
			throw new ClassificationInUseException();
		}
		deleteFlushing(() -> genreRepository.delete(genre));
	}

	// Series

	@Transactional(readOnly = true)
	public Page<Series> listSeries(Pageable pageable) {
		return seriesRepository.findAll(fixedOrder(pageable));
	}

	@Transactional(readOnly = true)
	public Page<AdminSeriesView> listSeriesViews(@Nullable String q, Pageable pageable) {
		Page<Series> page = (q == null || q.isBlank()) ? seriesRepository.findAll(fixedOrder(pageable))
				: seriesRepository.findAll(SeriesSpecifications.nameContains(q), fixedOrder(pageable));
		List<UUID> seriesIds = page.getContent().stream().map(Series::getId).toList();
		if (seriesIds.isEmpty()) {
			return page.map(s -> new AdminSeriesView(SeriesView.of(s, List.of()), 0L));
		}
		Map<UUID, List<Product>> bySeries = productRepository.findAllWithDetailsBySeriesIdIn(seriesIds)
			.stream()
			.collect(Collectors.groupingBy(p -> p.getSeries().getId()));
		return page.map(s -> toAdminSeriesView(s, bySeries.getOrDefault(s.getId(), List.of())));
	}

	@Transactional(readOnly = true)
	public Series getSeries(UUID id) {
		return seriesRepository.findById(id).orElseThrow(CatalogNotFoundException::new);
	}

	@Transactional(readOnly = true)
	public AdminSeriesView getSeriesView(UUID id) {
		Series series = getSeries(id);
		List<Product> products = productRepository.findAllWithDetailsBySeriesIdIn(List.of(id));
		return toAdminSeriesView(series, products);
	}

	public Series createSeries(String name, String description) {
		// Dentro de la transaccion: el incremento ocurre tras el commit y se omite si se revierte (FR-003, FR-004).
		catalogCache.invalidateAfterCommit();
		Series series = Series.create(name, description);
		requireFreeName(seriesRepository.existsByNormalizedName(series.getName(), series.getId()));
		return saveSeries(series);
	}

	public Series updateSeries(UUID id, String name, String description) {
		// Dentro de la transaccion: el incremento ocurre tras el commit y se omite si se revierte (FR-003, FR-004).
		catalogCache.invalidateAfterCommit();
		Series series = getSeries(id);
		requireFreeName(seriesRepository.existsByNormalizedName(stripped(name), id));
		series.rename(name);
		series.describe(description);
		return saveSeries(series);
	}

	public AdminSeriesView updateSeriesView(UUID id, String name, String description) {
		Series series = updateSeries(id, name, description);
		List<Product> products = productRepository.findAllWithDetailsBySeriesIdIn(List.of(id));
		return toAdminSeriesView(series, products);
	}

	public void deleteSeries(UUID id) {
		// Dentro de la transaccion: el incremento ocurre tras el commit y se omite si se revierte (FR-003, FR-004).
		catalogCache.invalidateAfterCommit();
		Series series = getSeries(id);
		if (productRepository.existsBySeriesId(id)) {
			throw new ClassificationInUseException();
		}
		deleteFlushing(() -> seriesRepository.delete(series));
	}

	private static AdminSeriesView toAdminSeriesView(Series series, List<Product> allProducts) {
		List<Product> published = allProducts.stream()
			.filter(p -> p.getStatus() == PublicationStatus.PUBLISHED)
			.toList();
		List<Product> metadataSource = published.isEmpty() ? allProducts : published;
		return new AdminSeriesView(SeriesView.of(series, metadataSource, published.size()), allProducts.size());
	}

	private static Map<UUID, Long> toCountMap(List<UUID> ids, Function<Collection<UUID>, List<IdCount>> counter) {
		if (ids.isEmpty()) {
			return Map.of();
		}
		return counter.apply(ids).stream().collect(Collectors.toMap(IdCount::getId, IdCount::getCount));
	}

	// Utilidades
	// Las comprobaciones de nombre se hacen antes de mutar la entidad gestionada: la consulta provocaría un
	// autoflush que lanzaría la violación del índice fuera del try de traducción.

	/** Recorte null-safe previo a la consulta; la validación completa la hace el dominio al mutar. */
	private static String stripped(String name) {
		if (name == null) {
			throw new IllegalArgumentException("name must not be null");
		}
		return name.strip();
	}

	private static void requireFreeName(boolean taken) {
		if (taken) {
			throw new ClassificationNameAlreadyInUseException();
		}
	}

	private Author saveAuthor(Author author) {
		try {
			return authorRepository.saveAndFlush(author);
		}
		catch (DataIntegrityViolationException e) {
			throw translateSave(e);
		}
	}

	private Publisher savePublisher(Publisher publisher) {
		try {
			return publisherRepository.saveAndFlush(publisher);
		}
		catch (DataIntegrityViolationException e) {
			throw translateSave(e);
		}
	}

	private Genre saveGenre(Genre genre) {
		try {
			return genreRepository.saveAndFlush(genre);
		}
		catch (DataIntegrityViolationException e) {
			throw translateSave(e);
		}
	}

	private Series saveSeries(Series series) {
		try {
			return seriesRepository.saveAndFlush(series);
		}
		catch (DataIntegrityViolationException e) {
			throw translateSave(e);
		}
	}

	private static RuntimeException translateSave(DataIntegrityViolationException e) {
		boolean duplicated = ConstraintNames.of(e).filter(NAME_UNIQUE_INDEXES::contains).isPresent();
		return duplicated ? new ClassificationNameAlreadyInUseException() : e;
	}

	/** Borra y fuerza el flush para que una FK violada por una carrera se traduzca a 409. */
	private void deleteFlushing(Runnable delete) {
		try {
			delete.run();
			productRepository.flush();
		}
		catch (DataIntegrityViolationException e) {
			boolean inUse = ConstraintNames.of(e).filter(IN_USE_FOREIGN_KEYS::contains).isPresent();
			throw inUse ? new ClassificationInUseException() : e;
		}
	}

	private static Pageable fixedOrder(Pageable pageable) {
		return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
				Sort.by(Sort.Direction.ASC, "name", "id"));
	}

}
