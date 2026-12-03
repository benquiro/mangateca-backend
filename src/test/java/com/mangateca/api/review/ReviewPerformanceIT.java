package com.mangateca.api.review;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.review.support.ReviewClient;

/**
 * SC-005: la lista de reseñas de un producto, su detalle y el listado del catálogo con calificaciones responden en
 * menos de 1 s con 100.000 reseñas y 10.000 productos publicados. Los datos se insertan por SQL.
 */
@Tag("performance")
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class ReviewPerformanceIT {

	private static final int PRODUCTS = 10_000;

	private static final int REVIEWS = 100_000;

	private static final int HOT_REVIEWS = 5_000;

	private static final Duration LIMIT = Duration.ofSeconds(1);

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private JdbcClient jdbc;

	private void cleanUp() {
		this.jdbc.sql("DELETE FROM reviews").update();
		this.jdbc.sql("DELETE FROM users WHERE email LIKE 'perf-author-%@example.com'").update();
		new CatalogTestData(this.jdbc).clear();
		// La BD se comparte entre IT: sin esto quedan estadísticas de 100.000 filas que cambian los planes de otros IT.
		analyze();
	}

	@Test
	@DisplayName("SC-005: con 100.000 reseñas y 10.000 productos, catálogo, detalle y lista de reseñas tardan menos de 1 s")
	void readsRespondInUnderOneSecond() {
		try {
			cleanUp();
			CatalogTestData catalog = new CatalogTestData(this.jdbc);
			UUID publisher = catalog.publisher("Editorial " + UUID.randomUUID());
			insertProducts(publisher);
			insertAuthors();
			insertReviews();
			analyze();
			ReviewClient client = new ReviewClient(this.restClient);
			String hot = "/api/v1/products/" + hotProduct();
			Map<String, String> routes = new LinkedHashMap<>();
			routes.put("listado del catálogo", "/api/v1/products?size=100");
			routes.put("detalle del producto caliente", hot);
			routes.put("reseñas createdAt,desc", hot + "/reviews");
			routes.put("reseñas rating,desc", hot + "/reviews?sort=rating,desc");
			routes.put("reseñas rating,asc", hot + "/reviews?sort=rating,asc");
			routes.put("reseñas página profunda", hot + "/reviews?page=40&size=100");

			routes.forEach((label, uri) -> {
				client.exchange(HttpMethod.GET, uri, null, null); // calentamiento
				long start = System.nanoTime();
				EntityExchangeResult<String> result = client.exchange(HttpMethod.GET, uri, null, null);
				Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

				assertThat(result.getStatus().value()).as(label).isEqualTo(200);
				assertThat(elapsed).as(label + " tardó " + elapsed.toMillis() + " ms").isLessThan(LIMIT);
			});

			String ids = this.jdbc.sql("SELECT string_agg(quote_literal(md5('perf-product-' || n)) || '::uuid', ',')"
					+ " FROM generate_series(1, 100) AS n").query(String.class).single();
			assertThat(plan("SELECT product_id, rating, count(*) FROM reviews WHERE status = 'VISIBLE'"
					+ " AND product_id IN (" + ids + ") GROUP BY product_id, rating"))
				.contains("reviews_product_rating_visible_idx");
			assertThat(plan("SELECT * FROM reviews WHERE product_id = '" + hotProduct() + "' AND status = 'VISIBLE'"
					+ " ORDER BY created_at DESC, id DESC LIMIT 20")).contains("reviews_product_created_idx");
		}
		finally {
			cleanUp();
		}
	}

	private UUID hotProduct() {
		return this.jdbc.sql("SELECT CAST(md5('perf-product-1') AS uuid)").query(UUID.class).single();
	}

	private String plan(String sql) {
		return String.join("\n", this.jdbc.sql("EXPLAIN " + sql).query(String.class).list());
	}

	private void analyze() {
		for (String table : List.of("reviews", "products", "users")) {
			this.jdbc.sql("ANALYZE " + table).update();
		}
	}

	private void insertProducts(UUID publisher) {
		this.jdbc.sql("""
				INSERT INTO products (id, type, status, title, synopsis, price, isbn, language, page_count,
				  publication_date, cover_url, publisher_id, series_id, volume_number, created_at, updated_at,
				  first_published_at)
				SELECT CAST(md5('perf-product-' || n) AS uuid), 'MANGA', 'PUBLISHED', 'Producto perf ' || n,
				  'Sinopsis de prueba', 9990, NULL, 'es', 192, DATE '2024-01-15', 'https://covers.example/cover.jpg',
				  :publisher, NULL, NULL, TIMESTAMPTZ '2025-01-01 00:00:00+00', TIMESTAMPTZ '2025-01-01 00:00:00+00',
				  TIMESTAMPTZ '2025-01-01 00:00:00+00'
				FROM generate_series(1, :products) AS n
				""").param("publisher", publisher).param("products", PRODUCTS).update();
	}

	/** Un autor por reseña del producto caliente (la única por autor y producto exige autores distintos). */
	private void insertAuthors() {
		this.jdbc.sql("""
				INSERT INTO users (id, email, display_name, password_hash, role, created_at, updated_at)
				SELECT CAST(md5('perf-author-' || n) AS uuid), 'perf-author-' || n || '@example.com',
				  'Autor ' || n, 'x', 'CUSTOMER', now(), now()
				FROM generate_series(1, :n) AS n
				""").param("n", HOT_REVIEWS).update();
	}

	/**
	 * 5.000 reseñas del producto 1 (autores 1..5000) y el resto repartidas en los demás productos con el autor
	 * {@code g % 5000}; el 10 % queda {@code HIDDEN} con datos de ocultación coherentes.
	 */
	private void insertReviews() {
		this.jdbc.sql("""
				INSERT INTO reviews (id, product_id, author_id, rating, comment, status, created_at, hidden_reason,
				  hidden_by, hidden_at)
				SELECT CAST(md5('perf-review-' || g) AS uuid),
				  CASE WHEN g <= :hot THEN CAST(md5('perf-product-1') AS uuid)
				       ELSE CAST(md5('perf-product-' || (2 + (g * 7919) % 9999)) AS uuid) END,
				  CAST(md5('perf-author-' || (1 + g % :hot)) AS uuid),
				  1 + g % 5, 'Comentario ' || g,
				  CASE WHEN g % 10 = 0 THEN 'HIDDEN' ELSE 'VISIBLE' END,
				  now() - g * interval '60 seconds',
				  CASE WHEN g % 10 = 0 THEN 'Motivo' END,
				  CASE WHEN g % 10 = 0 THEN CAST(md5('perf-admin') AS uuid) END,
				  CASE WHEN g % 10 = 0 THEN now() END
				FROM generate_series(1, :reviews) AS g
				ON CONFLICT DO NOTHING
				""").param("hot", HOT_REVIEWS).param("reviews", REVIEWS).update();
	}

}
