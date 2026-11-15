package com.mangateca.api.catalog.application.admin;

import com.mangateca.api.catalog.domain.Isbn;
import com.mangateca.api.catalog.domain.Money;
import com.mangateca.api.catalog.domain.ProductType;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Datos de un producto con referencias por ID. Autores y géneros repetidos cuentan como uno. */
public record ProductCommand(ProductType type, String title, String synopsis, Set<UUID> authorIds, UUID publisherId,
		Set<UUID> genreIds, @Nullable Isbn isbn, String language, int pageCount, LocalDate publicationDate, Money price,
		String coverUrl, @Nullable UUID seriesId, @Nullable Integer volumeNumber) {

	public ProductCommand {
		authorIds = new LinkedHashSet<>(authorIds);
		genreIds = new LinkedHashSet<>(genreIds);
	}
}
