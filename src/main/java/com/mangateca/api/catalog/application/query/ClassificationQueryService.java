package com.mangateca.api.catalog.application.query;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mangateca.api.catalog.application.CatalogNotFoundException;
import com.mangateca.api.catalog.domain.Author;
import com.mangateca.api.catalog.domain.AuthorRepository;
import com.mangateca.api.catalog.domain.Genre;
import com.mangateca.api.catalog.domain.GenreRepository;
import com.mangateca.api.catalog.domain.Product;
import com.mangateca.api.catalog.domain.ProductRepository;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.domain.Publisher;
import com.mangateca.api.catalog.domain.PublisherRepository;
import com.mangateca.api.catalog.domain.Series;
import com.mangateca.api.catalog.domain.SeriesRepository;
import com.mangateca.api.catalog.domain.SeriesSearchCriteria;
import com.mangateca.api.catalog.domain.SeriesSpecifications;

@Service
@Transactional(readOnly = true)
public class ClassificationQueryService {

	private final GenreRepository genreRepository;

	private final AuthorRepository authorRepository;

	private final PublisherRepository publisherRepository;

	private final SeriesRepository seriesRepository;

	private final ProductRepository productRepository;

	public ClassificationQueryService(GenreRepository genreRepository, AuthorRepository authorRepository,
			PublisherRepository publisherRepository, SeriesRepository seriesRepository,
			ProductRepository productRepository) {
		this.productRepository = productRepository;
		this.genreRepository = genreRepository;
		this.authorRepository = authorRepository;
		this.publisherRepository = publisherRepository;
		this.seriesRepository = seriesRepository;
	}

	public Series seriesDetail(UUID id) {
		return seriesRepository.findVisibleById(id).orElseThrow(CatalogNotFoundException::new);
	}

	/** Detalle enriquecido de una serie visible públicamente, agregado sobre sus volúmenes publicados (punto 1). */
	public SeriesView seriesViewDetail(UUID id) {
		Series series = seriesDetail(id);
		List<Product> volumes = productRepository.findAllWithDetailsBySeriesIdInAndStatus(List.of(id),
				PublicationStatus.PUBLISHED);
		return SeriesView.of(series, volumes);
	}

	/** Ficha pública de un autor; el recuento de títulos publicados se calcula al leer. */
	public AuthorProfileView authorProfile(UUID id) {
		Author author = authorRepository.findById(id).orElseThrow(CatalogNotFoundException::new);
		return new AuthorProfileView(author.getId(), author.getName(), author.getBiography(), author.getImageUrl(),
				productRepository.countByAuthorsIdAndStatus(id, PublicationStatus.PUBLISHED),
				TypeTitleCount.of(productRepository.countTypesByAuthor(id, PublicationStatus.PUBLISHED)));
	}

	/** Ficha pública de una editorial; el recuento de títulos publicados se calcula al leer. */
	public PublisherProfileView publisherProfile(UUID id) {
		Publisher publisher = publisherRepository.findById(id).orElseThrow(CatalogNotFoundException::new);
		return new PublisherProfileView(publisher.getId(), publisher.getName(), publisher.getDescription(),
				publisher.getImageUrl(), productRepository.countByPublisherIdAndStatus(id, PublicationStatus.PUBLISHED),
				TypeTitleCount.of(productRepository.countTypesByPublisher(id, PublicationStatus.PUBLISHED)));
	}

	public Page<Genre> listGenres(Pageable pageable) {
		return genreRepository.findVisible(fixedOrder(pageable));
	}

	public Page<Author> listAuthors(Pageable pageable) {
		return authorRepository.findVisible(fixedOrder(pageable));
	}

	public Page<Publisher> listPublishers(Pageable pageable) {
		return publisherRepository.findVisible(fixedOrder(pageable));
	}

	public Page<Series> listSeries(Pageable pageable) {
		return seriesRepository.findVisible(fixedOrder(pageable));
	}

	/** Listado enriquecido y filtrado de series visibles públicamente en dos consultas (sin N+1, puntos 1 y 2). */
	public Page<SeriesView> listSeriesViews(SeriesSearchCriteria criteria, Pageable pageable) {
		Page<Series> page = criteria.isEmpty() ? seriesRepository.findVisible(fixedOrder(pageable))
				: seriesRepository.findAll(SeriesSpecifications.visibleMatching(criteria), fixedOrder(pageable));
		List<UUID> seriesIds = page.getContent().stream().map(Series::getId).toList();
		if (seriesIds.isEmpty()) {
			return page.map(s -> SeriesView.of(s, List.of()));
		}
		Map<UUID, List<Product>> bySeries = productRepository
			.findAllWithDetailsBySeriesIdInAndStatus(seriesIds, PublicationStatus.PUBLISHED)
			.stream()
			.collect(Collectors.groupingBy(p -> p.getSeries().getId()));
		return page.map(s -> SeriesView.of(s, bySeries.getOrDefault(s.getId(), List.of())));
	}

	public Page<SeriesView> listSeriesViews(Pageable pageable) {
		return listSeriesViews(SeriesSearchCriteria.EMPTY, pageable);
	}

	private static Pageable fixedOrder(Pageable pageable) {
		return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
				Sort.by(Sort.Direction.ASC, "name", "id"));
	}

}
