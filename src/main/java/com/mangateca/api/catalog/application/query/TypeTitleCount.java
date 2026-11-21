package com.mangateca.api.catalog.application.query;

import com.mangateca.api.catalog.domain.ProductRepository.TypeCount;
import com.mangateca.api.catalog.domain.ProductType;
import java.util.Comparator;
import java.util.List;

/** Títulos publicados de un tipo, para las píldoras de las fichas de autor y editorial. */
public record TypeTitleCount(ProductType type, long titleCount) {

	/** Solo los tipos con al menos un título, en el orden del enum. */
	public static List<TypeTitleCount> of(List<TypeCount> rows) {
		return rows.stream()
			.filter(row -> row.getCount() > 0)
			.map(row -> new TypeTitleCount(row.getType(), row.getCount()))
			.sorted(Comparator.comparing(TypeTitleCount::type))
			.toList();
	}

}
