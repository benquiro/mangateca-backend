package com.mangateca.api.catalog.domain;

import jakarta.persistence.criteria.AbstractQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.query.criteria.HibernateCriteriaBuilder;
import org.springframework.data.jpa.domain.Specification;

/**
 * Especificaciones de coincidencia, relevancia y tolerancia a errores de escritura sobre el catálogo.
 */
public final class ProductTextSearch {

	static final char LIKE_ESCAPE = '\\';

	public static final int MAX_FUZZY_WORDS = 5;

	private static final int FUZZY_WORD_MIN_LENGTH = 4;

	private ProductTextSearch() {
	}

	/**
	 * Todas las palabras deben aparecer en el título, en algún autor, en el nombre de la serie (parcial) o en la
	 * sinopsis (palabra completa), o el texto completo debe ser exactamente el ISBN del producto.
	 */
	public static Specification<Product> matches(SearchText search) {
		return (root, query, cb) -> {
			List<Predicate> perWord = new ArrayList<>();
			for (String word : search.words()) {
				perWord.add(wordMatches(root, query, cb, word));
			}
			Predicate allWords = cb.and(perWord.toArray(new Predicate[0]));
			return search.isbn()
				.<Predicate>map(isbn -> cb.or(allWords, cb.equal(root.get("isbn"), isbn)))
				.orElse(allWords);
		};
	}

	/**
	 * Ordena por los 8 niveles de relevancia (FR-005) y desempata por fecha de primera publicación descendente e id
	 * ascendente (FR-006), aplicando el {@code ORDER BY} solo fuera de la consulta de conteo.
	 */
	public static Specification<Product> orderedByRelevance(SearchText search) {
		return (root, query, cb) -> {
			Class<?> resultType = query.getResultType();
			if (resultType == Long.class || resultType == long.class) {
				return null;
			}
			Expression<Integer> level = relevanceLevel(root, query, cb, search);
			query.orderBy(cb.asc(level), cb.desc(root.get("firstPublishedAt")), cb.asc(root.get("id")));
			return null;
		};
	}

	public static boolean supportsFuzzyFallback(SearchText search) {
		return search.words().size() <= MAX_FUZZY_WORDS;
	}

	/**
	 * Tolerancia a errores de escritura (FR-009): cada palabra debe coincidir en el título — las de menos de 4 letras
	 * por fragmento ({@code LIKE}) y las de 4 o más por fragmento o prefiltro {@code pg_trgm} ({@code %>}) antes de
	 * evaluar la distancia de Levenshtein ≤ 1 mediante {@code catalog_title_resembles}.
	 */
	public static Specification<Product> resembles(SearchText search) {
		return (root, query, cb) -> {
			List<Predicate> perWord = new ArrayList<>(search.words().size());
			Expression<String> normalizedTitle = normalized(cb, root.get("title"));
			for (String word : search.words()) {
				Expression<String> pattern = normalized(cb, param(cb, "%" + escapeLike(word) + "%"));
				Predicate fragment = cb.like(normalizedTitle, pattern, LIKE_ESCAPE);
				if (word.length() < FUZZY_WORD_MIN_LENGTH || !canMatchAlphanumericToken(word)) {
					perWord.add(fragment);
				}
				else {
					Predicate trgmPrefilter = cb.isTrue(
							cb.function("catalog_trgm_word_match", Boolean.class, root.get("title"), param(cb, word)));
					Predicate fuzzy = cb.and(trgmPrefilter, cb.isTrue(
							cb.function("catalog_title_resembles", Boolean.class, root.get("title"), param(cb, word))));
					perWord.add(cb.or(fragment, fuzzy));
				}
			}
			return cb.and(perWord.toArray(new Predicate[0]));
		};
	}

	private static boolean canMatchAlphanumericToken(String word) {
		// Un token de título solo contiene caracteres alfanuméricos; ≥2 separadores impiden Levenshtein ≤ 1.
		return word.codePoints().filter(cp -> !Character.isLetterOrDigit(cp)).count() <= 1;
	}

	/**
	 * Ordena los títulos parecidos por similitud de trigramas descendente y desempata por fecha de primera publicación
	 * descendente e id ascendente (FR-006, FR-009), solo fuera del conteo.
	 */
	public static Specification<Product> orderedBySimilarity(SearchText search) {
		return (root, query, cb) -> {
			Class<?> resultType = query.getResultType();
			if (resultType == Long.class || resultType == long.class) {
				return null;
			}
			Expression<Float> similarity = cb.function("similarity", Float.class, normalized(cb, root.get("title")),
					normalized(cb, param(cb, search.text())));
			query.orderBy(cb.desc(similarity), cb.desc(root.get("firstPublishedAt")), cb.asc(root.get("id")));
			return null;
		};
	}

	private static Expression<Integer> relevanceLevel(Root<Product> root, AbstractQuery<?> query, CriteriaBuilder cb,
			SearchText search) {
		Expression<String> normalizedTitle = normalized(cb, root.get("title"));
		Expression<String> normalizedText = normalized(cb, param(cb, search.text()));
		Expression<String> prefixPattern = normalized(cb, param(cb, escapeLike(search.text()) + "%"));

		Predicate[] allTitleWords = search.words()
			.stream()
			.map(w -> cb.isTrue(cb.function("catalog_word_match", Boolean.class, root.get("title"), param(cb, w))))
			.toArray(Predicate[]::new);

		CriteriaBuilder.Case<Integer> levelCase = cb.selectCase();
		search.isbn().ifPresent(isbn -> levelCase.when(cb.equal(root.get("isbn"), isbn), 1));
		levelCase.when(cb.equal(normalizedTitle, normalizedText), 2);
		levelCase.when(cb.like(normalizedTitle, prefixPattern, LIKE_ESCAPE), 3);
		levelCase.when(cb.and(allTitleWords), 4);
		return levelCase.otherwise(worstWordLevel(root, query, cb, search.words()));
	}

	private static Expression<Integer> worstWordLevel(Root<Product> root, AbstractQuery<?> query, CriteriaBuilder cb,
			List<String> words) {
		List<Expression<Integer>> levels = new ArrayList<>(words.size());
		for (String word : words) {
			levels.add(wordLevel(root, query, cb, word));
		}
		if (levels.size() == 1) {
			return levels.getFirst();
		}
		return cb.function("greatest", Integer.class, levels.toArray(Expression[]::new));
	}

	private static Expression<Integer> wordLevel(Root<Product> root, AbstractQuery<?> query, CriteriaBuilder cb,
			String word) {
		Expression<String> pattern = normalized(cb, param(cb, "%" + escapeLike(word) + "%"));

		Subquery<Integer> authorMatch = query.subquery(Integer.class);
		Root<Product> authored = authorMatch.correlate(root);
		var author = authored.join("authors");
		authorMatch.select(cb.literal(1))
			.where(cb.like(normalized(cb, author.<String>get("name")), pattern, LIKE_ESCAPE));

		Subquery<Integer> seriesMatch = query.subquery(Integer.class);
		Root<Product> seriesRoot = seriesMatch.correlate(root);
		var series = seriesRoot.join("series");
		seriesMatch.select(cb.literal(1))
			.where(cb.like(normalized(cb, series.<String>get("name")), pattern, LIKE_ESCAPE));

		return cb.<Integer>selectCase()
			.when(cb.like(normalized(cb, root.get("title")), pattern, LIKE_ESCAPE), 5)
			.when(cb.exists(authorMatch), 6)
			.when(cb.exists(seriesMatch), 7)
			.otherwise(8);
	}

	/**
	 * {@code id IN (títulos UNION autores UNION series UNION sinopsis)}: cada rama usa su propio índice; un {@code OR}
	 * con {@code EXISTS} correlacionado obligaría a recorrer toda la tabla.
	 */
	private static Predicate wordMatches(Root<Product> root, AbstractQuery<?> query, CriteriaBuilder cb, String word) {
		Expression<String> pattern = normalized(cb, param(cb, "%" + escapeLike(word) + "%"));

		Subquery<UUID> byTitle = query.subquery(UUID.class);
		Root<Product> titled = byTitle.from(Product.class);
		byTitle.select(titled.<UUID>get("id"))
			.where(cb.like(normalized(cb, titled.<String>get("title")), pattern, LIKE_ESCAPE));

		Subquery<UUID> byAuthor = query.subquery(UUID.class);
		Root<Product> authored = byAuthor.from(Product.class);
		var author = authored.join("authors");
		byAuthor.select(authored.<UUID>get("id"))
			.where(cb.like(normalized(cb, author.<String>get("name")), pattern, LIKE_ESCAPE));

		Subquery<UUID> bySeries = query.subquery(UUID.class);
		Root<Product> seriesRoot = bySeries.from(Product.class);
		var series = seriesRoot.join("series");
		bySeries.select(seriesRoot.<UUID>get("id"))
			.where(cb.like(normalized(cb, series.<String>get("name")), pattern, LIKE_ESCAPE));

		Subquery<UUID> bySynopsis = query.subquery(UUID.class);
		Root<Product> synRoot = bySynopsis.from(Product.class);
		bySynopsis.select(synRoot.<UUID>get("id"))
			.where(cb.isTrue(
					cb.function("catalog_word_match", Boolean.class, synRoot.<String>get("synopsis"), param(cb, word))));

		return root.<UUID>get("id")
			.in(((HibernateCriteriaBuilder) cb).union(byTitle, byAuthor, bySeries, bySynopsis));
	}

	private static Expression<String> param(CriteriaBuilder cb, String value) {
		return ((HibernateCriteriaBuilder) cb).value(value);
	}

	static Expression<String> normalized(CriteriaBuilder cb, Expression<String> argument) {
		return cb.function("catalog_normalize", String.class, argument);
	}

	static String escapeLike(String word) {
		return word.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
	}

}
