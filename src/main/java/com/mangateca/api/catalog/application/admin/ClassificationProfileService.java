package com.mangateca.api.catalog.application.admin;

import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mangateca.api.catalog.application.CatalogCache;
import com.mangateca.api.catalog.application.CatalogNotFoundException;
import com.mangateca.api.catalog.application.query.AuthorProfileView;
import com.mangateca.api.catalog.application.query.PublisherProfileView;
import com.mangateca.api.catalog.application.query.TypeTitleCount;
import com.mangateca.api.catalog.domain.Author;
import com.mangateca.api.catalog.domain.AuthorRepository;
import com.mangateca.api.catalog.domain.ProductRepository;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.domain.Publisher;
import com.mangateca.api.catalog.domain.PublisherRepository;

/** Edición de la ficha pública (biografía o descripción e imagen) de autores y editoriales (FR-010). */
@Service
@Transactional
@PreAuthorize("hasRole('ADMIN')")
public class ClassificationProfileService {

	private final AuthorRepository authorRepository;

	private final PublisherRepository publisherRepository;

	private final ProductRepository productRepository;

	private final CatalogCache catalogCache;

	public ClassificationProfileService(AuthorRepository authorRepository, PublisherRepository publisherRepository,
			ProductRepository productRepository, CatalogCache catalogCache) {
		this.productRepository = productRepository;
		this.authorRepository = authorRepository;
		this.publisherRepository = publisherRepository;
		this.catalogCache = catalogCache;
	}

	public AuthorProfileView updateAuthorProfile(UUID id, @Nullable String biography, @Nullable String imageUrl) {
		Author author = this.authorRepository.findById(id).orElseThrow(CatalogNotFoundException::new);
		author.updateProfile(biography, imageUrl);
		this.catalogCache.invalidateAfterCommit();
		Author saved = this.authorRepository.saveAndFlush(author);
		return new AuthorProfileView(saved.getId(), saved.getName(), saved.getBiography(), saved.getImageUrl(),
				this.productRepository.countByAuthorsIdAndStatus(id, PublicationStatus.PUBLISHED),
				TypeTitleCount.of(this.productRepository.countTypesByAuthor(id, PublicationStatus.PUBLISHED)));
	}

	public PublisherProfileView updatePublisherProfile(UUID id, @Nullable String description, @Nullable String imageUrl) {
		Publisher publisher = this.publisherRepository.findById(id).orElseThrow(CatalogNotFoundException::new);
		publisher.updateProfile(description, imageUrl);
		this.catalogCache.invalidateAfterCommit();
		Publisher saved = this.publisherRepository.saveAndFlush(publisher);
		return new PublisherProfileView(saved.getId(), saved.getName(), saved.getDescription(), saved.getImageUrl(),
				this.productRepository.countByPublisherIdAndStatus(id, PublicationStatus.PUBLISHED),
				TypeTitleCount.of(this.productRepository.countTypesByPublisher(id, PublicationStatus.PUBLISHED)));
	}

}
