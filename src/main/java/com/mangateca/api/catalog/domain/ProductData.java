package com.mangateca.api.catalog.domain;

import com.mangateca.api.catalog.Money;
import java.time.LocalDate;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Datos de un producto para crearlo o reemplazarlo. Portador de datos sin lógica.
 */
public record ProductData(ProductType type, String title, String synopsis, Set<Author> authors, Publisher publisher,
		Set<Genre> genres, @Nullable Isbn isbn, String language, int pageCount, LocalDate publicationDate,
		Money price, String coverUrl, @Nullable Series series, @Nullable Integer volumeNumber) {
}
