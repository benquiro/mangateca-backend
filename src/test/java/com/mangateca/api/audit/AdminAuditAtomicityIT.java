package com.mangateca.api.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.audit.support.AuditTestClient;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.identity.domain.UserRepository;
import com.mangateca.api.identity.support.IdentityTestClient;
import com.mangateca.api.identity.support.IdentityTestClient.Session;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.payment.SimulatedNotificationQueue;
import com.mangateca.api.order.payment.WebhookSigner;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.order.support.PaymentNotificationClient;
import java.time.Clock;
import tools.jackson.databind.JsonNode;

import static com.mangateca.api.order.support.OrderClient.json;
import static com.mangateca.api.order.support.OrderClient.validAddress;

/**
 * FR-007: el cambio y su entrada se aplican juntos o no se aplican. El fallo del registro es real (una restricción
 * {@code CHECK (false)} añadida a la tabla, sin mocks). La restricción se quita siempre al terminar. La suite no corre
 * IT en paralelo, así que no hace falta aislar la clase.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class AdminAuditAtomicityIT {

	private static final String BLOCK = "admin_audit_entries_test_block_ck";

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private TransactionTemplate transactionTemplate;

	@Autowired
	private SimulatedNotificationQueue notificationQueue;

	@Autowired
	private WebhookSigner signer;

	@Autowired
	private Clock clock;

	private final UUID adminId = UUID.randomUUID();

	private String adminToken;

	@BeforeEach
	void setUp() {
		this.adminToken = this.tokens.token(this.adminId.toString(), List.of("ADMIN"), "atomic@mangateca.example");
	}

	@AfterEach
	void unblock() {
		this.jdbc.sql("ALTER TABLE admin_audit_entries DROP CONSTRAINT IF EXISTS " + BLOCK).update();
	}

	@Test
	@DisplayName("US4-2: si el registro falla, el cambio de precio no se aplica")
	void priceChangeIsRolledBackWhenTheEntryFails() {
		CatalogTestData catalog = new CatalogTestData(this.jdbc);
		String suffix = UUID.randomUUID().toString();
		UUID publisher = catalog.publisher("Editorial " + suffix);
		UUID author = catalog.author("Autor " + suffix);
		UUID genre = catalog.genre("Género " + suffix);
		JsonNode created = AuditTestClient.json(post("/api/v1/admin/products", body("Producto", 9990, publisher,
				author, genre)));
		UUID id = UUID.fromString(created.path("id").asString());
		long version = created.path("version").asLong();
		blockTheAuditTable();

		EntityExchangeResult<String> replaced = put("/api/v1/admin/products/" + id,
				body("Producto", 12990, publisher, author, genre).replace("}", ",\"version\":" + version + "}"));

		assertServerErrorProblem(replaced);
		unblock();
		JsonNode product = AuditTestClient.json(get("/api/v1/admin/products/" + id));
		assertThat(product.path("price").asLong()).isEqualTo(9990);
		assertThat(product.path("version").asLong()).isEqualTo(version);
	}

	@Test
	@DisplayName("US4-2: si el registro falla, la cuenta conserva su rol")
	void roleChangeIsRolledBackWhenTheEntryFails() {
		IdentityTestClient identity = new IdentityTestClient(this.restClient, this.userRepository,
				this.transactionTemplate);
		Session admin = identity.registerAdminAndLogin();
		Session customer = identity.registerAndLogin();
		blockTheAuditTable();

		EntityExchangeResult<String> result = put("/api/v1/admin/users/" + customer.userId() + "/role",
				"{\"role\":\"ADMIN\"}", admin.accessToken());

		assertServerErrorProblem(result);
		unblock();
		assertThat(this.jdbc.sql("SELECT role FROM users WHERE id = :id")
			.param("id", customer.userId())
			.query(String.class)
			.single()).isEqualTo("CUSTOMER");
	}

	@Test
	@DisplayName("US4-2: si el registro falla, el ajuste de stock no se aplica")
	void stockAdjustmentIsRolledBackWhenTheEntryFails() {
		CatalogTestData catalog = new CatalogTestData(this.jdbc);
		InventoryTestData inventory = new InventoryTestData(this.jdbc);
		UUID product = CartTestData.publishedProduct(catalog, inventory, "P " + UUID.randomUUID(), 1000, 10);
		blockTheAuditTable();

		EntityExchangeResult<String> result = post("/api/v1/admin/products/" + product + "/stock-movements",
				"{\"delta\":-3,\"reason\":\"LOSS\",\"version\":0}");

		assertServerErrorProblem(result);
		unblock();
		assertThat(((Number) inventory.findStock(product).orElseThrow().get("quantity")).intValue()).isEqualTo(10);
		assertThat(this.jdbc.sql("SELECT count(*) FROM stock_movements WHERE product_id = :id")
			.param("id", product)
			.query(Long.class)
			.single()).isZero();
	}

	@Test
	@DisplayName("US4-2: si el registro falla, la orden sigue pagada y sin fila nueva de historial")
	void orderShipmentIsRolledBackWhenTheEntryFails() {
		CatalogTestData catalog = new CatalogTestData(this.jdbc);
		InventoryTestData inventory = new InventoryTestData(this.jdbc);
		CartTestData carts = new CartTestData(this.jdbc);
		OrderTestData orders = new OrderTestData(this.jdbc);
		OrderClient orderClient = new OrderClient(this.restClient);
		PaymentNotificationClient webhooks = new PaymentNotificationClient(this.restClient, this.notificationQueue,
				this.signer, this.clock);
		this.notificationQueue.drain();
		UUID product = CartTestData.publishedProduct(catalog, inventory, "P " + UUID.randomUUID(), 1000, 10);
		UUID customer = UUID.randomUUID();
		String customerToken = this.tokens.token(customer.toString(), List.of("CUSTOMER"), "c@example.com");
		carts.line(carts.cart(customer), product, 1, 1);
		UUID order = UUID.fromString(json(orderClient.place(4990, validAddress(), customerToken)).path("id")
			.asString());
		webhooks.payAndConfirm(orderClient, order, "tok_visa", customerToken);
		int history = orders.statusChanges(order).size();
		blockTheAuditTable();

		EntityExchangeResult<String> result = orderClient.adminShip(order, "CHILEXPRESS", "CHX-123456",
				this.adminToken);

		assertServerErrorProblem(result);
		unblock();
		assertThat(orders.status(order)).isEqualTo("PAID");
		assertThat(orders.statusChanges(order)).hasSize(history);
	}

	private void blockTheAuditTable() {
		this.jdbc.sql("ALTER TABLE admin_audit_entries ADD CONSTRAINT " + BLOCK + " CHECK (false) NOT VALID")
			.update();
	}

	private static void assertServerErrorProblem(EntityExchangeResult<String> result) {
		assertThat(result.getStatus().is5xxServerError()).as(result.getResponseBody()).isTrue();
		assertThat(result.getResponseHeaders().getContentType().isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
			.isTrue();
	}

	private String body(String title, long price, UUID publisher, UUID author, UUID genre) {
		return """
				{"title":"%s","type":"MANGA","synopsis":"Sinopsis","authorIds":["%s"],"publisherId":"%s",\
				"genreIds":["%s"],"language":"es","pageCount":192,"publicationDate":"2024-01-15","price":%d,\
				"coverUrl":"https://covers.example/cover.jpg"}""".formatted(title, author, publisher, genre, price);
	}

	private EntityExchangeResult<String> post(String uri, String body) {
		return this.restClient.post()
			.uri(uri)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + this.adminToken)
			.contentType(MediaType.APPLICATION_JSON)
			.body(body)
			.exchange()
			.returnResult(String.class);
	}

	private EntityExchangeResult<String> put(String uri, String body) {
		return put(uri, body, this.adminToken);
	}

	private EntityExchangeResult<String> put(String uri, String body, String token) {
		return this.restClient.put()
			.uri(uri)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
			.contentType(MediaType.APPLICATION_JSON)
			.body(body)
			.exchange()
			.returnResult(String.class);
	}

	private EntityExchangeResult<String> get(String uri) {
		return this.restClient.get()
			.uri(uri)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + this.adminToken)
			.exchange()
			.returnResult(String.class);
	}

}
