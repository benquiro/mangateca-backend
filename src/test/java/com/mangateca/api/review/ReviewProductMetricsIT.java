package com.mangateca.api.review;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.test.context.support.WithMockUser;

import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.review.application.ReviewAuthorService;
import com.mangateca.api.review.application.ReviewModerationService;
import com.mangateca.api.review.domain.ReviewStatus;
import com.mangateca.api.review.support.ReviewTestData;

/** R1 / FR-002: editar, borrar, ocultar y volver a mostrar recalcula {@code rating_count}/{@code rating_sum} con las reseñas VISIBLE. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class ReviewProductMetricsIT {

	private static final Instant D1 = Instant.parse("2026-11-01T12:00:00Z");

	@Autowired
	private ReviewAuthorService author;

	@Autowired
	private ReviewModerationService moderation;

	@Autowired
	private ReviewTestData reviews;

	@Autowired
	private JdbcClient jdbc;

	private CatalogTestData catalog;

	private UUID product;

	private UUID ana;

	private UUID luis;

	private UUID admin;

	@BeforeEach
	void setUp() {
		this.catalog = new CatalogTestData(this.jdbc);
		clearAll();
		this.product = this.catalog.product("Berserk 1", this.catalog.publisher("Editorial"))
			.status(PublicationStatus.PUBLISHED)
			.insert();
		this.ana = this.reviews.customer("Ana");
		this.luis = this.reviews.customer("Luis");
		this.admin = this.reviews.admin("Admin");
	}

	@AfterEach
	void tearDown() {
		clearAll();
	}

	private void clearAll() {
		this.reviews.clear();
		this.catalog.clear();
	}

	@Test
	@DisplayName("R1: editar una reseña propia cambia la suma sin cambiar el recuento")
	@WithMockUser(roles = "CUSTOMER")
	void shouldRecalculateOnEdit() {
		UUID anaReview = this.reviews.review(this.product, this.ana, 5, null, D1);
		this.reviews.review(this.product, this.luis, 3, null, D1);

		this.author.edit(this.ana, anaReview, 2, "Peor de lo esperado");

		assertThat(metrics()).containsEntry("rating_count", 2).containsEntry("rating_sum", 5);
	}

	@Test
	@DisplayName("R1: borrar una reseña propia la descuenta")
	@WithMockUser(roles = "CUSTOMER")
	void shouldRecalculateOnDelete() {
		UUID anaReview = this.reviews.review(this.product, this.ana, 5, null, D1);
		this.reviews.review(this.product, this.luis, 3, null, D1);

		this.author.delete(this.ana, anaReview);

		assertThat(metrics()).containsEntry("rating_count", 1).containsEntry("rating_sum", 3);
	}

	@Test
	@DisplayName("R1: ocultar una reseña la saca del agregado y volver a mostrarla la devuelve")
	@WithMockUser(roles = "ADMIN")
	void shouldRecalculateOnHideAndShow() {
		UUID anaReview = this.reviews.review(this.product, this.ana, 5, null, D1);
		this.reviews.review(this.product, this.luis, 3, null, D1);

		this.moderation.changeStatus(this.admin, "admin@example.com", anaReview, ReviewStatus.HIDDEN, "Spam");
		assertThat(metrics()).containsEntry("rating_count", 1).containsEntry("rating_sum", 3);

		this.moderation.changeStatus(this.admin, "admin@example.com", anaReview, ReviewStatus.VISIBLE, null);
		assertThat(metrics()).containsEntry("rating_count", 2).containsEntry("rating_sum", 8);
	}

	@Test
	@DisplayName("R1: sin reseñas visibles el agregado queda en 0 y 0")
	@WithMockUser(roles = "ADMIN")
	void shouldBeZeroWithoutVisibleReviews() {
		UUID anaReview = this.reviews.review(this.product, this.ana, 4, null, D1);

		this.moderation.changeStatus(this.admin, "admin@example.com", anaReview, ReviewStatus.HIDDEN, "Spam");

		assertThat(metrics()).containsEntry("rating_count", 0).containsEntry("rating_sum", 0);
	}

	private Map<String, Object> metrics() {
		return this.jdbc.sql("SELECT * FROM product_metrics WHERE product_id = :id")
			.param("id", this.product)
			.query()
			.singleRow();
	}

}
