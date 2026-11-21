package com.mangateca.api.catalog.application.admin;

import com.mangateca.api.catalog.domain.Isbn;
import com.mangateca.api.catalog.Money;
import com.mangateca.api.catalog.domain.ProductType;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import com.mangateca.api.catalog.domain.AuthorRole;
import org.jspecify.annotations.Nullable;

/** Datos de un producto con referencias por ID. Autores y géneros repetidos cuentan como uno. */
public record ProductCommand(ProductType type, String title, String synopsis, Set<UUID> authorIds, UUID publisherId,
		Set<UUID> genreIds, @Nullable Isbn isbn, String language, int pageCount, LocalDate publicationDate, Money price,
		String coverUrl, @Nullable UUID seriesId, @Nullable Integer volumeNumber,
		Map<UUID, AuthorRole> authorRoles) {

	/** Comando sin roles de autor. */
	public ProductCommand(ProductType type, String title, String synopsis, Set<UUID> authorIds, UUID publisherId,
			Set<UUID> genreIds, @Nullable Isbn isbn, String language, int pageCount, LocalDate publicationDate,
			Money price, String coverUrl, @Nullable UUID seriesId, @Nullable Integer volumeNumber) {
		this(type, title, synopsis, authorIds, publisherId, genreIds, isbn, language, pageCount, publicationDate, price,
				coverUrl, seriesId, volumeNumber, Map.of());
	}


	public ProductCommand {
		authorIds = new LinkedHashSet<>(authorIds);
		genreIds = new LinkedHashSet<>(genreIds);
		authorRoles = authorRoles == null ? Map.of() : new LinkedHashMap<>(authorRoles);
	}
}
