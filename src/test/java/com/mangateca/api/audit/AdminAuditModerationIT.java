package com.mangateca.api.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.audit.support.AuditTestClient;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.review.support.ReviewClient;
import com.mangateca.api.review.support.ReviewTestData;
import tools.jackson.databind.JsonNode;

/** H15: cambios de estado/borrado de productos y moderacion de resenas dejan entradas de auditoria. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class AdminAuditModerationIT {

	private static final String EMAIL_A = "mod-a@mangateca.example";

	private static final String EMAIL_B = "mod-b@mangateca.example";

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private ReviewTestData reviews;

	private CatalogTestData catalog;

	private AuditTestClient audit;

	private ReviewClient reviewClient;

	private final UUID adminA = UUID.randomUUID();

	private final UUID adminB = UUID.randomUUID();

	private UUID author;

	private UUID publisher;

	private UUID genre;

	@BeforeEach
	void setUp() {
		this.catalog = new CatalogTestData(this.jdbc);
		this.audit = new AuditTestClient(this.client);
		this.reviewClient = new ReviewClient(this.client);
		clearAll();
		String suffix = UUID.randomUUID().toString();
		this.author = this.catalog.author("Autor " + suffix);
		this.publisher = this.catalog.publisher("Editorial " + suffix);
		this.genre = this.catalog.genre("Genero " + suffix);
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
	@DisplayName("H15: publicar, despublicar y eliminar productos registran PRODUCT_STATUS; fallos 409/401 no registran")
	void productStatusChangesAndDeletionAreAudited() {
		JsonNode created = createProduct("Producto ciclo " + UUID.randomUUID(), 9990);
		UUID productId = UUID.fromString(created.path("id").asString());
		long version = created.path("version").asLong();

		assertThat(statusEntriesOf(productId).path("content")).isEmpty();

		EntityExchangeResult<String> published = changeProductStatus(productId, "PUBLISHED", version, tokenA());
		assertThat(published.getStatus().value()).as(published.getResponseBody()).isEqualTo(200);
		long publishedVersion = AuditTestClient.json(published).path("version").asLong();

		EntityExchangeResult<String> unpublished = changeProductStatus(productId, "UNPUBLISHED", publishedVersion,
				tokenB());
		assertThat(unpublished.getStatus().value()).as(unpublished.getResponseBody()).isEqualTo(200);

		EntityExchangeResult<String> stale = changeProductStatus(productId, "PUBLISHED", publishedVersion, tokenA());
		assertThat(stale.getStatus().value()).isEqualTo(409);

		String tokenWithoutEmail = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"));
		EntityExchangeResult<String> unauthenticated = changeProductStatus(productId, "PUBLISHED",
				publishedVersion + 1, tokenWithoutEmail);
		assertThat(unauthenticated.getStatus().value()).isEqualTo(401);

		JsonNode entries = statusEntriesOf(productId).path("content");
		assertThat(entries).hasSize(2);
		JsonNode second = entries.get(0);
		JsonNode first = entries.get(1);

		assertThat(second.path("changeType").asString()).isEqualTo("PRODUCT_STATUS");
		assertThat(second.path("resource").path("type").asString()).isEqualTo("PRODUCT");
		assertThat(second.path("previousValue").asString()).isEqualTo("PUBLISHED");
		assertThat(second.path("newValue").asString()).isEqualTo("UNPUBLISHED");
		assertThat(second.path("actor").path("id").asString()).isEqualTo(this.adminB.toString());
		assertThat(second.path("actor").path("email").asString()).isEqualTo(EMAIL_B);
		assertThat(second.path("note").isNull()).isTrue();

		assertThat(first.path("previousValue").asString()).isEqualTo("DRAFT");
		assertThat(first.path("newValue").asString()).isEqualTo("PUBLISHED");
		assertThat(first.path("actor").path("id").asString()).isEqualTo(this.adminA.toString());
		assertThat(first.path("actor").path("email").asString()).isEqualTo(EMAIL_A);

		JsonNode draftToDelete = createProduct("Producto borrable " + UUID.randomUUID(), 5990);
		UUID draftId = UUID.fromString(draftToDelete.path("id").asString());
		long draftVersion = draftToDelete.path("version").asLong();

		EntityExchangeResult<String> unauthorizedDelete = deleteProduct(draftId, draftVersion, tokenWithoutEmail);
		assertThat(unauthorizedDelete.getStatus().value()).isEqualTo(401);
		assertThat(statusEntriesOf(draftId).path("content")).isEmpty();

		EntityExchangeResult<String> deleted = deleteProduct(draftId, draftVersion, tokenB());
		assertThat(deleted.getStatus().value()).isEqualTo(204);

		JsonNode deleteEntries = statusEntriesOf(draftId).path("content");
		assertThat(deleteEntries).hasSize(1);
		JsonNode deletionEntry = deleteEntries.get(0);
		assertThat(deletionEntry.path("changeType").asString()).isEqualTo("PRODUCT_STATUS");
		assertThat(deletionEntry.path("resource").path("type").asString()).isEqualTo("PRODUCT");
		assertThat(deletionEntry.path("resource").path("id").asString()).isEqualTo(draftId.toString());
		assertThat(deletionEntry.path("previousValue").asString()).isEqualTo("DRAFT");
		assertThat(deletionEntry.path("newValue").asString()).isEqualTo("DELETED");
		assertThat(deletionEntry.path("actor").path("id").asString()).isEqualTo(this.adminB.toString());
		assertThat(deletionEntry.path("actor").path("email").asString()).isEqualTo(EMAIL_B);
	}

	@Test
	@DisplayName("H15: ocultar y restaurar resenas registran REVIEW_STATUS con motivo en note; fallos no registran")
	void reviewModerationStatusChangesAreAuditedAndFilterable() {
		String productTitle = "Manga Resena " + UUID.randomUUID();
		UUID product = this.catalog.product(productTitle, this.publisher)
			.status(PublicationStatus.PUBLISHED)
			.insert();
		UUID customer = this.reviews.customer("Lectora");
		UUID reviewId = this.reviews.review(product, customer, 5, "Excelente tomo",
				Instant.parse("2026-11-01T12:00:00Z"));

		EntityExchangeResult<String> hidden = this.reviewClient.changeStatus(reviewId,
				Map.of("status", "HIDDEN", "reason", "  Spam publicitario  "), tokenA());
		assertThat(hidden.getStatus().value()).as(hidden.getResponseBody()).isEqualTo(200);

		JsonNode hiddenAudit = this.audit.listOk(tokenB(),
				"resourceType=REVIEW&resourceId=" + reviewId + "&changeType=REVIEW_STATUS");
		assertThat(hiddenAudit.path("content")).hasSize(1);
		JsonNode hideEntry = hiddenAudit.path("content").get(0);
		assertThat(hideEntry.path("changeType").asString()).isEqualTo("REVIEW_STATUS");
		assertThat(hideEntry.path("resource").path("type").asString()).isEqualTo("REVIEW");
		assertThat(hideEntry.path("resource").path("id").asString()).isEqualTo(reviewId.toString());
		assertThat(hideEntry.path("resource").path("label").asString()).as("punto 22")
			.isEqualTo("Reseña de " + productTitle);
		assertThat(hideEntry.path("previousValue").asString()).isEqualTo("VISIBLE");
		assertThat(hideEntry.path("newValue").asString()).isEqualTo("HIDDEN");
		assertThat(hideEntry.path("note").asString()).isEqualTo("Spam publicitario");
		assertThat(hideEntry.path("reason").isNull()).isTrue();
		assertThat(hideEntry.path("refundReference").isNull()).isTrue();
		assertThat(hideEntry.path("actor").path("id").asString()).isEqualTo(this.adminA.toString());
		assertThat(hideEntry.path("actor").path("email").asString()).isEqualTo(EMAIL_A);

		EntityExchangeResult<String> restored = this.reviewClient.changeStatus(reviewId, Map.of("status", "VISIBLE"),
				tokenB());
		assertThat(restored.getStatus().value()).as(restored.getResponseBody()).isEqualTo(200);

		EntityExchangeResult<String> conflict = this.reviewClient.changeStatus(reviewId, Map.of("status", "VISIBLE"),
				tokenB());
		assertThat(conflict.getStatus().value()).isEqualTo(409);

		String tokenWithoutEmail = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"));
		EntityExchangeResult<String> unauthorized = this.reviewClient.changeStatus(reviewId,
				Map.of("status", "HIDDEN", "reason", "Spam"), tokenWithoutEmail);
		assertThat(unauthorized.getStatus().value()).isEqualTo(401);

		JsonNode allEntries = this.audit.listOk(tokenA(), "resourceType=REVIEW&resourceId=" + reviewId).path("content");
		assertThat(allEntries).hasSize(2);
		JsonNode restoreEntry = allEntries.get(0);
		assertThat(restoreEntry.path("changeType").asString()).isEqualTo("REVIEW_STATUS");
		assertThat(restoreEntry.path("previousValue").asString()).isEqualTo("HIDDEN");
		assertThat(restoreEntry.path("newValue").asString()).isEqualTo("VISIBLE");
		assertThat(restoreEntry.path("note").isNull()).isTrue();
		assertThat(restoreEntry.path("actor").path("id").asString()).isEqualTo(this.adminB.toString());
		assertThat(restoreEntry.path("actor").path("email").asString()).isEqualTo(EMAIL_B);
	}

	private JsonNode createProduct(String title, long price) {
		String body = """
				{"title":"%s","type":"MANGA","synopsis":"Sinopsis","authorIds":["%s"],"publisherId":"%s",\
				"genreIds":["%s"],"language":"es","pageCount":192,"publicationDate":"2024-01-15","price":%d,\
				"coverUrl":"https://covers.example/cover.jpg"}"""
			.formatted(title, this.author, this.publisher, this.genre, price);
		EntityExchangeResult<String> created = this.client.post()
			.uri("/api/v1/admin/products")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA())
			.contentType(MediaType.APPLICATION_JSON)
			.body(body)
			.exchange()
			.returnResult(String.class);
		assertThat(created.getStatus().value()).as(created.getResponseBody()).isEqualTo(201);
		return AuditTestClient.json(created);
	}

	private EntityExchangeResult<String> changeProductStatus(UUID id, String status, long version, String token) {
		return this.client.put()
			.uri("/api/v1/admin/products/" + id + "/status")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
			.contentType(MediaType.APPLICATION_JSON)
			.body("{\"status\":\"%s\",\"version\":%d}".formatted(status, version))
			.exchange()
			.returnResult(String.class);
	}

	private EntityExchangeResult<String> deleteProduct(UUID id, long version, String token) {
		return this.client.method(HttpMethod.DELETE)
			.uri("/api/v1/admin/products/" + id + "?version=" + version)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
			.exchange()
			.returnResult(String.class);
	}

	private JsonNode statusEntriesOf(UUID productId) {
		return this.audit.listOk(tokenB(), "resourceType=PRODUCT&resourceId=" + productId + "&changeType=PRODUCT_STATUS");
	}

	private String tokenA() {
		return this.tokens.token(this.adminA.toString(), List.of("ADMIN"), EMAIL_A);
	}

	private String tokenB() {
		return this.tokens.token(this.adminB.toString(), List.of("ADMIN"), EMAIL_B);
	}

}
