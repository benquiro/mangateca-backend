package com.mangateca.api.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.catalog.application.CatalogCache;
import com.mangateca.api.catalog.application.admin.ProductAdmin;
import com.mangateca.api.catalog.application.admin.ProductAdminService;
import com.mangateca.api.catalog.application.admin.ProductCommand;
import com.mangateca.api.catalog.domain.Money;
import com.mangateca.api.catalog.domain.Product;
import com.mangateca.api.catalog.domain.ProductType;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.review.application.RatingCache;
import com.mangateca.api.review.application.ReviewModerationService;
import com.mangateca.api.review.domain.ReviewStatus;
import com.mangateca.api.review.support.ReviewTestData;
import com.mangateca.api.support.TwoInstances;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Coherencia de cache distribuida entre dos instancias (T019, US2-1, FR-010, FR-011, SC-003).
 */
class MultiInstanceCatalogCacheIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	@TempDir
	Path tempDir;

	@Test
	@DisplayName("US2-1 / SC-003: cambio de catalogo y moderacion en A invalida de inmediato 1000 lecturas A/B; rollback no invalida")
	void shouldInvalidateCatalogAndRatingsAcrossInstancesAndSkipOnRollback() throws Exception {
		try (TwoInstances two = TwoInstances.launch(this.tempDir, Map.of("spring.cache.type", "caffeine"))) {
			JdbcClient jdbc = two.a().getBean(JdbcClient.class);
			CatalogTestData catalog = new CatalogTestData(jdbc);
			ReviewTestData reviews = new ReviewTestData(jdbc);
			catalog.clear();
			reviews.clear();

			UUID publisherId = catalog.publisher("Editorial Multi");
			UUID authorId = catalog.author("Autor Multi");
			UUID genreId = catalog.genre("Seinen");
			UUID adminId = reviews.admin("Admin Cache");
			UUID customerId = reviews.customer("Cliente Cache");
			UUID productId = catalog.product("Titulo Inicial", publisherId)
				.authors(authorId)
				.genres(genreId)
				.insert();
			UUID reviewId = reviews.review(productId, customerId, 5, "Excelente", Instant.parse("2026-11-01T10:00:00Z"));

			HttpClient http = HttpClient.newHttpClient();
			// Ambas instancias sirven y guardan en sus caches Caffeine el estado inicial
			JsonNode initialA = getProduct(http, two.baseUrlA(), productId);
			JsonNode initialB = getProduct(http, two.baseUrlB(), productId);
			assertThat(initialA.path("title").asString()).isEqualTo("Titulo Inicial");
			assertThat(initialB.path("title").asString()).isEqualTo("Titulo Inicial");
			assertThat(initialA.path("rating").path("count").asLong()).isEqualTo(1L);
			assertThat(initialB.path("rating").path("count").asLong()).isEqualTo(1L);

			// Calentar tambien la cache de resenas consultando directamente RatingCache en B
			ProductAdminService adminService = two.a().getBean(ProductAdminService.class);
			org.springframework.security.core.context.SecurityContextHolder.getContext()
				.setAuthentication(new org.springframework.security.authentication.TestingAuthenticationToken("admin",
						"x", "ROLE_ADMIN"));
			try {
				Product current = adminService.get(productId);
				ProductCommand update = new ProductCommand(ProductType.MANGA, "Titulo Actualizado", "Sinopsis",
						Set.of(authorId), publisherId, Set.of(genreId), null, "es", 192, LocalDate.of(2024, 1, 15),
						Money.clp(9990), "https://covers.example/cover.jpg", null, null);
				adminService.replace(productId, current.getVersion(), update,
						new ProductAdmin(adminId, reviews.email(adminId)));

				two.a()
					.getBean(ReviewModerationService.class)
					.changeStatus(adminId, reviewId, ReviewStatus.HIDDEN, "Moderada para prueba");
			}
			finally {
				org.springframework.security.core.context.SecurityContextHolder.clearContext();
			}

			// 1000 lecturas alternadas A/B tras ambos commits: 0 respuestas con datos viejos
			for (int i = 0; i < 1000; i++) {
				String base = (i % 2 == 0) ? two.baseUrlA() : two.baseUrlB();
				JsonNode node = getProduct(http, base, productId);
				assertThat(node.path("title").asString())
					.as("Lectura %d en %s", i, base)
					.isEqualTo("Titulo Actualizado");
				assertThat(node.path("rating").path("count").asLong())
					.as("Calificacion lectura %d en %s", i, base)
					.isZero();
			}

			// Un rollback NO incrementa las generaciones de catalogo ni de calificaciones
			CatalogCache catalogA = two.a().getBean(CatalogCache.class);
			CatalogCache catalogB = two.b().getBean(CatalogCache.class);
			RatingCache ratingA = two.a().getBean(RatingCache.class);
			RatingCache ratingB = two.b().getBean(RatingCache.class);

			long catalogGenBefore = catalogB.generation();
			long ratingGenBefore = ratingB.generation();

			TransactionTemplate tx = two.a().getBean(TransactionTemplate.class);
			tx.executeWithoutResult(status -> {
				catalogA.invalidateAfterCommit();
				ratingA.invalidateAfterCommit();
				status.setRollbackOnly();
			});

			assertThat(catalogB.generation()).isEqualTo(catalogGenBefore);
			assertThat(ratingB.generation()).isEqualTo(ratingGenBefore);
		}
	}

	private static JsonNode getProduct(HttpClient http, String baseUrl, UUID productId) throws Exception {
		HttpResponse<String> response = http.send(
				HttpRequest.newBuilder(URI.create(baseUrl + "/api/v1/products/" + productId)).GET().build(),
				HttpResponse.BodyHandlers.ofString());
		assertThat(response.statusCode()).isEqualTo(200);
		return MAPPER.readTree(response.body());
	}

}
