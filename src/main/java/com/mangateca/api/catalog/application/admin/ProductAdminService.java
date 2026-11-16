package com.mangateca.api.catalog.application.admin;

import com.mangateca.api.catalog.ProductCreated;
import com.mangateca.api.catalog.ProductPriceChanged;
import com.mangateca.api.catalog.ProductStatusChanged;
import com.mangateca.api.catalog.application.CatalogCache;
import com.mangateca.api.catalog.application.CatalogNotFoundException;
import com.mangateca.api.catalog.domain.Author;
import com.mangateca.api.catalog.domain.AuthorRepository;
import com.mangateca.api.catalog.domain.Genre;
import com.mangateca.api.catalog.domain.GenreRepository;
import com.mangateca.api.catalog.domain.Isbn;
import com.mangateca.api.catalog.Money;
import com.mangateca.api.catalog.domain.Product;
import com.mangateca.api.catalog.domain.ProductData;
import com.mangateca.api.catalog.domain.ProductRepository;
import com.mangateca.api.catalog.domain.ProductSearchCriteria;
import com.mangateca.api.catalog.domain.ProductSpecifications;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.domain.Publisher;
import com.mangateca.api.catalog.domain.PublisherRepository;
import com.mangateca.api.catalog.domain.Series;
import com.mangateca.api.catalog.domain.SeriesRepository;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Gestión administrativa de productos. */
@Service
@Transactional
@PreAuthorize("hasRole('ADMIN')")
public class ProductAdminService {

	private static final String UNKNOWN_MESSAGE = "La referencia no existe";

	private final ProductRepository productRepository;

	private final AuthorRepository authorRepository;

	private final GenreRepository genreRepository;

	private final PublisherRepository publisherRepository;

	private final SeriesRepository seriesRepository;

	private final Clock clock;

	private final ApplicationEventPublisher events;

	private final CatalogCache catalogCache;

	public ProductAdminService(ProductRepository productRepository, AuthorRepository authorRepository,
			GenreRepository genreRepository, PublisherRepository publisherRepository,
			SeriesRepository seriesRepository, Clock clock, ApplicationEventPublisher events,
			CatalogCache catalogCache) {
		this.catalogCache = catalogCache;
		this.productRepository = productRepository;
		this.authorRepository = authorRepository;
		this.genreRepository = genreRepository;
		this.publisherRepository = publisherRepository;
		this.seriesRepository = seriesRepository;
		this.clock = clock;
		this.events = events;
	}

	@Transactional(readOnly = true)
	public Page<Product> list(ProductSearchCriteria criteria, @Nullable PublicationStatus status,
			Pageable pageable) {
		boolean ranked = criteria.ranking() != null;
		Pageable effectivePageable = pageable.getSort().isSorted() || ranked ? pageable
				: PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
						Sort.by(Sort.Direction.DESC, "createdAt", "id"));
		return productRepository.findPage(ProductSpecifications.matching(criteria)
			.and(ProductSpecifications.hasStatus(status))
			.and(ProductSpecifications.rankedBy(criteria.ranking())), effectivePageable);
	}

	@Transactional(readOnly = true)
	public Product get(UUID id) {
		return productRepository.findWithDetailsById(id).orElseThrow(CatalogNotFoundException::new);
	}

	public Product create(ProductCommand command, ProductAdmin by) {
		// Dentro de la transaccion: el incremento ocurre tras el commit y se omite si se revierte (FR-003, FR-004).
		catalogCache.invalidateAfterCommit();
		ProductData data = resolve(command);
		Product product = Product.create(data, clock);
		checkUniqueness(product.getIsbn(), product.getSeries(), product.getVolumeNumber(), product.getId());
		Product saved;
		try {
			saved = productRepository.saveAndFlush(product);
		}
		catch (DataIntegrityViolationException ex) {
			throw translate(ex);
		}
		events.publishEvent(new ProductCreated(saved.getId(), saved.getCreatedAt()));
		events.publishEvent(new ProductPriceChanged(saved.getId(), null, saved.getPrice().amount(), Money.CURRENCY,
				by.id(), by.email(), saved.getCreatedAt()));
		return saved;
	}

	public Product replace(UUID id, long version, ProductCommand command, ProductAdmin by) {
		// Dentro de la transaccion: el incremento ocurre tras el commit y se omite si se revierte (FR-003, FR-004).
		catalogCache.invalidateAfterCommit();
		Product product = productRepository.findWithDetailsById(id).orElseThrow(CatalogNotFoundException::new);
		Long current = product.getVersion();
		if (current == null || current != version) {
			throw new StaleProductVersionException();
		}
		ProductData data = resolve(command);
		checkUniqueness(data.isbn(), data.series(), data.volumeNumber(), id);
		Money previousPrice = product.getPrice();
		Product saved;
		try {
			product.replace(data, clock);
			saved = productRepository.saveAndFlush(product);
		}
		catch (ObjectOptimisticLockingFailureException ex) {
			throw new StaleProductVersionException();
		}
		catch (DataIntegrityViolationException ex) {
			throw translate(ex);
		}
		if (!previousPrice.equals(saved.getPrice())) {
			events.publishEvent(new ProductPriceChanged(id, previousPrice.amount(), saved.getPrice().amount(),
					Money.CURRENCY, by.id(), by.email(), saved.getUpdatedAt()));
		}
		return saved;
	}

	public Product changeStatus(UUID id, PublicationStatus target, long version, ProductAdmin by) {
		// Dentro de la transaccion: el incremento ocurre tras el commit y se omite si se revierte (FR-003, FR-004).
		catalogCache.invalidateAfterCommit();
		Product product = productRepository.findWithDetailsById(id).orElseThrow(CatalogNotFoundException::new);
		Long current = product.getVersion();
		if (current == null || current != version) {
			throw new StaleProductVersionException();
		}
		PublicationStatus previousStatus = product.getStatus();
		if (!previousStatus.canTransitionTo(target)) {
			throw new StatusTransitionNotAllowedException();
		}
		switch (target) {
			case PUBLISHED -> product.publish(clock);
			case UNPUBLISHED -> product.unpublish(clock);
			// Inalcanzable: canTransitionTo ya rechaza DRAFT; solo por exhaustividad del switch.
			case DRAFT -> throw new StatusTransitionNotAllowedException();
		}
		try {
			Product saved = productRepository.saveAndFlush(product);
			events.publishEvent(new ProductStatusChanged(saved.getId(), previousStatus.name(),
					saved.getStatus().name(), by.id(), by.email(), clock.instant()));
			return saved;
		}
		catch (ObjectOptimisticLockingFailureException ex) {
			throw new StaleProductVersionException();
		}
	}

	public void delete(UUID id, long version, ProductAdmin by) {
		// Dentro de la transaccion: el incremento ocurre tras el commit y se omite si se revierte (FR-003, FR-004).
		catalogCache.invalidateAfterCommit();
		Product product = productRepository.findWithDetailsById(id).orElseThrow(CatalogNotFoundException::new);
		Long current = product.getVersion();
		if (current == null || current != version) {
			throw new StaleProductVersionException();
		}
		if (!product.isDeletable()) {
			throw new ProductNotDeletableException();
		}
		String previousStatus = product.getStatus().name();
		try {
			productRepository.delete(product);
			productRepository.flush();
			events.publishEvent(new ProductStatusChanged(id, previousStatus, "DELETED", by.id(), by.email(),
					clock.instant()));
		}
		catch (ObjectOptimisticLockingFailureException ex) {
			throw new StaleProductVersionException();
		}
	}

	private ProductData resolve(ProductCommand command) {
		List<UnknownReferenceException.FieldError> errors = new ArrayList<>();
		Set<Author> authors = findAll(command.authorIds(), authorRepository::findAllById, Author::getId, "authorIds",
				errors);
		Set<Genre> genres = findAll(command.genreIds(), genreRepository::findAllById, Genre::getId, "genreIds",
				errors);
		Optional<Publisher> publisher = publisherRepository.findById(command.publisherId());
		if (publisher.isEmpty()) {
			errors.add(unknown("publisherId"));
		}
		Series series = null;
		UUID seriesId = command.seriesId();
		if (seriesId != null) {
			series = seriesRepository.findById(seriesId).orElse(null);
			if (series == null) {
				errors.add(unknown("seriesId"));
			}
		}
		if (!errors.isEmpty()) {
			throw new UnknownReferenceException(errors);
		}
		return new ProductData(command.type(), command.title(), command.synopsis(), authors, publisher.orElseThrow(),
				genres, command.isbn(), command.language(), command.pageCount(), command.publicationDate(),
				command.price(), command.coverUrl(), series, command.volumeNumber());
	}

	private static <T> Set<T> findAll(Set<UUID> ids, Function<Set<UUID>, List<T>> finder, Function<T, UUID> idOf,
			String field, List<UnknownReferenceException.FieldError> errors) {
		List<T> found = finder.apply(ids);
		if (new HashSet<>(found.stream().map(idOf).toList()).size() != ids.size()) {
			errors.add(unknown(field));
		}
		return new LinkedHashSet<>(found);
	}

	private void checkUniqueness(@Nullable Isbn isbn, @Nullable Series series, @Nullable Integer volume, UUID id) {
		if (isbn != null && productRepository.existsByIsbnAndIdNot(isbn, id)) {
			throw new IsbnAlreadyInUseException();
		}
		if (series != null && volume != null
				&& productRepository.existsBySeriesIdAndVolumeNumberAndIdNot(series.getId(), volume, id)) {
			throw new VolumeAlreadyInUseException();
		}
	}

	private RuntimeException translate(DataIntegrityViolationException ex) {
		String name = ConstraintNames.of(ex).orElse("");
		return switch (name) {
			case "products_isbn_uk" -> new IsbnAlreadyInUseException();
			case "products_series_volume_uk" -> new VolumeAlreadyInUseException();
			case "products_publisher_id_fkey" -> new UnknownReferenceException(List.of(unknown("publisherId")));
			case "products_series_id_fkey" -> new UnknownReferenceException(List.of(unknown("seriesId")));
			case "product_authors_author_id_fkey" -> new UnknownReferenceException(List.of(unknown("authorIds")));
			case "product_genres_genre_id_fkey" -> new UnknownReferenceException(List.of(unknown("genreIds")));
			default -> ex;
		};
	}

	private static UnknownReferenceException.FieldError unknown(String field) {
		return new UnknownReferenceException.FieldError(field, UNKNOWN_MESSAGE);
	}

}
