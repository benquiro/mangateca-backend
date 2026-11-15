package com.mangateca.api.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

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
import com.mangateca.api.catalog.support.CatalogTestData;
import tools.jackson.databind.JsonNode;

/** US1: cada creación de producto y cada reemplazo que cambia el precio deja una entrada PRODUCT_PRICE. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class AdminAuditPriceIT {

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	private AuditTestClient audit;

	private final UUID adminA = UUID.randomUUID();

	private final UUID adminB = UUID.randomUUID();

	private UUID publisher;

	private UUID author;

	private UUID genre;

	@BeforeEach
	void setUp() {
		this.audit = new AuditTestClient(this.client);
		CatalogTestData catalog = new CatalogTestData(this.jdbc);
		String suffix = UUID.randomUUID().toString();
		this.publisher = catalog.publisher("Editorial " + suffix);
		this.author = catalog.author("Autor " + suffix);
		this.genre = catalog.genre("Género " + suffix);
	}

	@Test
	@DisplayName("US1-1: reemplazar 12990 → 14990 deja una entrada con autor, anterior y nuevo, visible para otro administrador")
	void replacingThePriceRecordsOneEntry() {
		JsonNode product = createProduct("Producto precio", 12990);
		UUID id = UUID.fromString(product.path("id").asString());
		Instant before = Instant.now().truncatedTo(ChronoUnit.MILLIS);

		EntityExchangeResult<String> replaced = replace(id, product.path("version").asLong(), "Producto precio",
				14990, tokenA());

		Instant after = Instant.now();
		assertThat(replaced.getStatus().value()).isEqualTo(200);
		JsonNode entries = entriesOf(id);
		assertThat(entries.path("content")).hasSize(2);
		JsonNode change = entries.path("content").get(0);
		assertThat(change.path("changeType").asString()).isEqualTo("PRODUCT_PRICE");
		assertThat(change.path("resource").path("type").asString()).isEqualTo("PRODUCT");
		assertThat(change.path("resource").path("id").asString()).isEqualTo(id.toString());
		assertThat(change.path("actor").path("id").asString()).isEqualTo(this.adminA.toString());
		assertThat(change.path("actor").path("email").asString()).isEqualTo("a@mangateca.example");
		assertThat(change.path("previousValue").asString()).isEqualTo("12990 CLP");
		assertThat(change.path("newValue").asString()).isEqualTo("14990 CLP");
		assertThat(Instant.parse(change.path("occurredAt").asString())).isBetween(before, after);
	}

	@Test
	@DisplayName("US1-2: crear un producto con 9990 deja una entrada sin valor anterior")
	void creatingAProductRecordsTheInitialPrice() {
		JsonNode product = createProduct("Producto nuevo", 9990);
		UUID id = UUID.fromString(product.path("id").asString());

		JsonNode entries = entriesOf(id);

		assertThat(entries.path("content")).hasSize(1);
		JsonNode creation = entries.path("content").get(0);
		assertThat(creation.path("previousValue").isNull()).isTrue();
		assertThat(creation.path("newValue").asString()).isEqualTo("9990 CLP");
		assertThat(creation.path("actor").path("id").asString()).isEqualTo(this.adminA.toString());
	}

	@Test
	@DisplayName("US1-3: reemplazar cambiando solo título o descripción no deja ninguna entrada nueva")
	void replacingWithoutChangingThePriceRecordsNothing() {
		JsonNode product = createProduct("Título original", 9990);
		UUID id = UUID.fromString(product.path("id").asString());

		EntityExchangeResult<String> replaced = replace(id, product.path("version").asLong(), "Título nuevo", 9990,
				tokenA());

		assertThat(replaced.getStatus().value()).isEqualTo(200);
		assertThat(entriesOf(id).path("content")).hasSize(1);
	}

	@Test
	@DisplayName("US1-4: reemplazo con versión desactualizada → 409 y ninguna entrada nueva")
	void staleVersionRecordsNothing() {
		JsonNode product = createProduct("Producto versión", 9990);
		UUID id = UUID.fromString(product.path("id").asString());
		long staleVersion = product.path("version").asLong() + 7;

		EntityExchangeResult<String> replaced = replace(id, staleVersion, "Producto versión", 19990, tokenA());

		assertThat(replaced.getStatus().value()).isEqualTo(409);
		assertThat(entriesOf(id).path("content")).hasSize(1);
	}

	@Test
	@DisplayName("Concurrencia: dos cambios de precio con la misma versión → uno 200, uno 409 y una sola entrada nueva")
	void concurrentReplacesRecordASingleEntry() throws Exception {
		JsonNode product = createProduct("Producto concurrente", 10000);
		UUID id = UUID.fromString(product.path("id").asString());
		long version = product.path("version").asLong();
		CountDownLatch start = new CountDownLatch(1);

		CompletableFuture<EntityExchangeResult<String>> first = CompletableFuture.supplyAsync(() -> {
			await(start);
			return replace(id, version, "Producto concurrente", 11000, tokenA());
		});
		CompletableFuture<EntityExchangeResult<String>> second = CompletableFuture.supplyAsync(() -> {
			await(start);
			return replace(id, version, "Producto concurrente", 12000, tokenB());
		});
		start.countDown();

		List<Integer> statuses = List.of(first.get().getStatus().value(), second.get().getStatus().value());
		assertThat(statuses).containsExactlyInAnyOrder(200, 409);
		JsonNode entries = entriesOf(id);
		assertThat(entries.path("content")).hasSize(2);
		assertThat(entries.path("content").get(0).path("previousValue").asString()).isEqualTo("10000 CLP");
	}

	@Test
	@DisplayName("Producto borrado: sus entradas siguen saliendo al filtrar por su id")
	void entriesSurviveProductDeletion() {
		JsonNode product = createProduct("Producto efímero", 5990);
		UUID id = UUID.fromString(product.path("id").asString());

		EntityExchangeResult<String> deleted = this.client.method(HttpMethod.DELETE)
			.uri("/api/v1/admin/products/" + id + "?version=" + product.path("version").asLong())
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA())
			.exchange()
			.returnResult(String.class);

		assertThat(deleted.getStatus().value()).isEqualTo(204);
		JsonNode entries = entriesOf(id);
		assertThat(entries.path("content")).hasSize(2);
		assertThat(entries.path("content").get(0).path("changeType").asString()).isEqualTo("PRODUCT_STATUS");
		assertThat(entries.path("content").get(0).path("previousValue").asString()).isEqualTo("DRAFT");
		assertThat(entries.path("content").get(0).path("newValue").asString()).isEqualTo("DELETED");
		assertThat(entries.path("content").get(1).path("changeType").asString()).isEqualTo("PRODUCT_PRICE");
		assertThat(entries.path("content").get(1).path("newValue").asString()).isEqualTo("5990 CLP");
	}

	@Test
	@DisplayName("Sin claim email en el token, crear un producto responde 401 y no deja ninguna entrada")
	void missingEmailClaimIsRejected() {
		UUID subject = UUID.randomUUID();
		String tokenWithoutEmail = this.tokens.token(subject.toString(), List.of("ADMIN"));

		EntityExchangeResult<String> created = post(body("Producto sin correo", 9990), tokenWithoutEmail);

		assertThat(created.getStatus().value()).isEqualTo(401);
		assertThat(this.audit.listOk(tokenB(), "actorId=" + subject).path("content")).isEmpty();
	}

	@Test
	@DisplayName("Sin cuenta habilitada en AccountEmails, reemplazar un producto responde 401 y no deja entrada ni cambia el precio")
	void replaceWithoutEmailClaimIsRejected() {
		JsonNode product = createProduct("Producto sin correo PUT", 9990);
		UUID id = UUID.fromString(product.path("id").asString());
		String tokenWithoutEmail = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"));

		EntityExchangeResult<String> replaced = replace(id, product.path("version").asLong(),
				"Producto sin correo PUT", 19990, tokenWithoutEmail);

		assertThat(replaced.getStatus().value()).isEqualTo(401);
		assertThat(entriesOf(id).path("content")).hasSize(1);
	}

	private JsonNode createProduct(String title, long price) {
		EntityExchangeResult<String> created = post(body(title, price), tokenA());
		assertThat(created.getStatus().value()).as(created.getResponseBody()).isEqualTo(201);
		return AuditTestClient.json(created);
	}

	private EntityExchangeResult<String> post(String body, String token) {
		return this.client.post()
			.uri("/api/v1/admin/products")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
			.contentType(MediaType.APPLICATION_JSON)
			.body(body)
			.exchange()
			.returnResult(String.class);
	}

	private EntityExchangeResult<String> replace(UUID id, long version, String title, long price, String token) {
		String body = body(title, price);
		body = body.substring(0, body.length() - 1) + ",\"version\":" + version + "}";
		return this.client.put()
			.uri("/api/v1/admin/products/" + id)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
			.contentType(MediaType.APPLICATION_JSON)
			.body(body)
			.exchange()
			.returnResult(String.class);
	}

	private String body(String title, long price) {
		return """
				{"title":"%s","type":"MANGA","synopsis":"Sinopsis","authorIds":["%s"],"publisherId":"%s",\
				"genreIds":["%s"],"language":"es","pageCount":192,"publicationDate":"2024-01-15","price":%d,\
				"coverUrl":"https://covers.example/cover.jpg"}"""
			.formatted(title, this.author, this.publisher, this.genre, price);
	}

	/** Consulta con el token del otro administrador, para demostrar que la auditoría la ve cualquier ADMIN. */
	private JsonNode entriesOf(UUID productId) {
		return this.audit.listOk(tokenB(), "resourceType=PRODUCT&resourceId=" + productId);
	}

	private String tokenA() {
		return this.tokens.token(this.adminA.toString(), List.of("ADMIN"), "a@mangateca.example");
	}

	private String tokenB() {
		return this.tokens.token(this.adminB.toString(), List.of("ADMIN"), "b@mangateca.example");
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await();
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
	}

}
