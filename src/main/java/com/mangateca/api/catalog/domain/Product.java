package com.mangateca.api.catalog.domain;

import com.mangateca.api.catalog.Money;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "products")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Product {

	public static final int TITLE_MAX_LENGTH = 300;

	public static final int LANGUAGE_MAX_LENGTH = 35;

	public static final int COVER_URL_MAX_LENGTH = 2048;

	public static final String COVER_URL_REGEX = "^https://\\S+$";

	public static Product create(ProductData data, Clock clock) {
		Product product = new Product();
		product.apply(data);
		Instant now = clock.instant();
		product.id = UUID.randomUUID();
		product.status = PublicationStatus.DRAFT;
		product.createdAt = now;
		product.updatedAt = now;
		product.firstPublishedAt = null;
		return product;
	}

	public void publish(Clock clock) {
		requireTransition(PublicationStatus.PUBLISHED);
		Instant now = clock.instant();
		this.status = PublicationStatus.PUBLISHED;
		if (this.firstPublishedAt == null) {
			this.firstPublishedAt = now;
		}
		this.updatedAt = now;
	}

	public void unpublish(Clock clock) {
		requireTransition(PublicationStatus.UNPUBLISHED);
		this.status = PublicationStatus.UNPUBLISHED;
		this.updatedAt = clock.instant();
	}

	public boolean isDeletable() {
		return status == PublicationStatus.DRAFT;
	}

	private void requireTransition(PublicationStatus target) {
		if (!status.canTransitionTo(target)) {
			throw new IllegalStateException("cannot transition from " + status + " to " + target);
		}
	}

	public void replace(ProductData data, Clock clock) {
		apply(data);
		this.updatedAt = clock.instant();
	}

	private void apply(ProductData data) {
		requireNonNull(data.type(), "type");
		requireNonNull(data.publisher(), "publisher");
		requireNonNull(data.publicationDate(), "publicationDate");
		requireNonNull(data.price(), "price");
		requireText(data.title(), "title", TITLE_MAX_LENGTH);
		requireText(data.synopsis(), "synopsis", Integer.MAX_VALUE);
		requireText(data.language(), "language", LANGUAGE_MAX_LENGTH);
		if (data.pageCount() <= 0) {
			throw new IllegalArgumentException("pageCount must be positive");
		}
		if (data.authors() == null || data.authors().isEmpty()) {
			throw new IllegalArgumentException("authors must not be empty");
		}
		if (data.genres() == null || data.genres().isEmpty()) {
			throw new IllegalArgumentException("genres must not be empty");
		}
		String cover = data.coverUrl();
		if (cover == null || cover.length() > COVER_URL_MAX_LENGTH || !cover.matches(COVER_URL_REGEX)) {
			throw new IllegalArgumentException("coverUrl is invalid");
		}
		if ((data.series() == null) != (data.volumeNumber() == null)) {
			throw new IllegalArgumentException("series and volumeNumber must be provided together");
		}
		Integer volume = data.volumeNumber();
		if (volume != null && volume <= 0) {
			throw new IllegalArgumentException("volumeNumber must be positive");
		}

		this.type = data.type();
		this.title = data.title();
		this.synopsis = data.synopsis();
		this.publisher = data.publisher();
		this.isbn = data.isbn();
		this.language = data.language();
		this.pageCount = data.pageCount();
		this.publicationDate = data.publicationDate();
		this.price = data.price();
		this.coverUrl = cover;
		this.series = data.series();
		this.volumeNumber = volume;
		this.authors.clear();
		this.authors.addAll(data.authors());
		Set<UUID> authorIds = data.authors().stream().map(Author::getId).collect(Collectors.toSet());
		if (!authorIds.containsAll(data.authorRoles().keySet())) {
			throw new IllegalArgumentException("authorRoles must refer to authors of the product");
		}
		this.authorRoles.keySet().retainAll(data.authorRoles().keySet());
		this.authorRoles.putAll(data.authorRoles());
		this.genres.clear();
		this.genres.addAll(data.genres());
	}

	private static void requireNonNull(@Nullable Object value, String field) {
		if (value == null) {
			throw new IllegalArgumentException(field + " must not be null");
		}
	}

	private static void requireText(@Nullable String value, String field, int maxLength) {
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException(field + " must not be blank");
		}
		if (value.length() > maxLength) {
			throw new IllegalArgumentException(field + " is too long");
		}
	}

	@Id
	private UUID id;

	@Enumerated(EnumType.STRING)
	@Column(name = "type", nullable = false, length = 10)
	private ProductType type;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 12)
	private PublicationStatus status;

	@Column(name = "title", nullable = false, length = 300)
	private String title;

	@Column(name = "synopsis", nullable = false, columnDefinition = "text")
	private String synopsis;

	@Convert(converter = MoneyConverter.class)
	@Column(name = "price", nullable = false, precision = 12, scale = 0)
	private Money price;

	@Convert(converter = IsbnConverter.class)
	@Column(name = "isbn", length = 13)
	private @Nullable Isbn isbn;

	@Column(name = "language", nullable = false, length = 35)
	private String language;

	@Column(name = "page_count", nullable = false)
	private int pageCount;

	@Column(name = "publication_date", nullable = false)
	private LocalDate publicationDate;

	@Column(name = "cover_url", nullable = false, length = 2048)
	private String coverUrl;

	@Column(name = "volume_number")
	private @Nullable Integer volumeNumber;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Version
	@Column(name = "version", nullable = false)
	private @Nullable Long version;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Column(name = "first_published_at")
	private @Nullable Instant firstPublishedAt;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "publisher_id", nullable = false)
	private Publisher publisher;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "series_id")
	private @Nullable Series series;

	@ManyToMany
	@JoinTable(name = "product_authors", joinColumns = @JoinColumn(name = "product_id"),
			inverseJoinColumns = @JoinColumn(name = "author_id"))
	@OrderBy("name, id")
	private Set<Author> authors = new LinkedHashSet<>();

	/** Papel de los autores que lo tienen definido; los demás no tienen rol. Solo contiene autores del producto. */
	@ElementCollection
	@CollectionTable(name = "product_author_roles", joinColumns = @JoinColumn(name = "product_id"))
	@MapKeyColumn(name = "author_id")
	@Column(name = "role", nullable = false, length = 16)
	@Enumerated(EnumType.STRING)
	private Map<UUID, AuthorRole> authorRoles = new LinkedHashMap<>();

	@ManyToMany
	@JoinTable(name = "product_genres", joinColumns = @JoinColumn(name = "product_id"),
			inverseJoinColumns = @JoinColumn(name = "genre_id"))
	@OrderBy("name, id")
	private Set<Genre> genres = new LinkedHashSet<>();

}
