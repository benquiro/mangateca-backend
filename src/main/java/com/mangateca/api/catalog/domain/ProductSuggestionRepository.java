package com.mangateca.api.catalog.domain;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Sugerencias de búsqueda por prefijo de palabra (R7). Las tres consultas usan el índice GIN de
 * {@code to_tsvector('simple', catalog_normalize(…))} y reciben la {@code tsquery} como parámetro enlazado.
 */
public interface ProductSuggestionRepository extends Repository<Product, UUID> {

	@Query(nativeQuery = true, value = """
			SELECT p.id AS id, p.title AS title, p.cover_url AS coverUrl
			FROM products p
			WHERE p.status = 'PUBLISHED'
			  AND to_tsvector('simple', catalog_normalize(p.title)) @@ to_tsquery('simple', :query)
			ORDER BY p.first_published_at DESC, p.id
			LIMIT 5""")
	List<TitleRow> findTitles(@Param("query") String query);

	@Query(nativeQuery = true, value = """
			SELECT a.id AS id, a.name AS name
			FROM authors a
			WHERE to_tsvector('simple', catalog_normalize(a.name)) @@ to_tsquery('simple', :query)
			  AND EXISTS (SELECT 1 FROM product_authors pa JOIN products p ON p.id = pa.product_id
			              WHERE pa.author_id = a.id AND p.status = 'PUBLISHED')
			ORDER BY a.name, a.id
			LIMIT 5""")
	List<NameRow> findAuthors(@Param("query") String query);

	@Query(nativeQuery = true, value = """
			SELECT s.id AS id, s.name AS name
			FROM series s
			WHERE to_tsvector('simple', catalog_normalize(s.name)) @@ to_tsquery('simple', :query)
			  AND EXISTS (SELECT 1 FROM products p WHERE p.series_id = s.id AND p.status = 'PUBLISHED')
			ORDER BY s.name, s.id
			LIMIT 5""")
	List<NameRow> findSeries(@Param("query") String query);

	interface TitleRow {

		UUID getId();

		String getTitle();

		String getCoverUrl();

	}

	interface NameRow {

		UUID getId();

		String getName();

	}

}
