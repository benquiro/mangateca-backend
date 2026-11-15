package com.mangateca.api.catalog.application.admin;

import java.util.Set;
import java.util.UUID;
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
import com.mangateca.api.catalog.domain.Author;
import com.mangateca.api.catalog.domain.AuthorRepository;
import com.mangateca.api.catalog.domain.Genre;
import com.mangateca.api.catalog.domain.GenreRepository;
import com.mangateca.api.catalog.domain.ProductRepository;
import com.mangateca.api.catalog.domain.Publisher;
import com.mangateca.api.catalog.domain.PublisherRepository;
import com.mangateca.api.catalog.domain.Series;
import com.mangateca.api.catalog.domain.SeriesRepository;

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

	// Autores (sin unicidad de nombre)

	@Transactional(readOnly = true)
	public Page<Author> listAuthors(Pageable pageable) {
		return authorRepository.findAll(fixedOrder(pageable));
	}

	@Transactional(readOnly = true)
	public Author getAuthor(UUID id) {
		return authorRepository.findById(id).orElseThrow(CatalogNotFoundException::new);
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
	public Publisher getPublisher(UUID id) {
		return publisherRepository.findById(id).orElseThrow(CatalogNotFoundException::new);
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
	public Genre getGenre(UUID id) {
		return genreRepository.findById(id).orElseThrow(CatalogNotFoundException::new);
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
	public Series getSeries(UUID id) {
		return seriesRepository.findById(id).orElseThrow(CatalogNotFoundException::new);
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

	public void deleteSeries(UUID id) {
		// Dentro de la transaccion: el incremento ocurre tras el commit y se omite si se revierte (FR-003, FR-004).
		catalogCache.invalidateAfterCommit();
		Series series = getSeries(id);
		if (productRepository.existsBySeriesId(id)) {
			throw new ClassificationInUseException();
		}
		deleteFlushing(() -> seriesRepository.delete(series));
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
