package com.mangateca.api.wishlist;

import static com.mangateca.api.wishlist.support.WishlistClient.json;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.wishlist.support.WishlistClient;
import com.mangateca.api.wishlist.support.WishlistTestData;

import tools.jackson.databind.JsonNode;

import static com.mangateca.api.ProblemDetailsAssertions.assertProblemDetails;

/** 024 US1 y US2: añadir, quitar y consultar la lista de deseos (FR-002 a FR-008, FR-017). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class WishlistItemsIT {

	private static final Instant NOW = Instant.parse("2026-11-13T15:00:00Z");

	private static final String FULL = "urn:mangateca:problem:wishlist-full";

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MutableClock clock;

	@Autowired
	private WishlistTestData wishlist;

	private WishlistClient client;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private UUID publisher;

	private UUID customer;

	private String customerToken;

	@BeforeEach
	void setUp() {
		this.clock.set(NOW);
		this.client = new WishlistClient(this.restClient);
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		clearAll();
		this.publisher = this.catalog.publisher("Editorial " + UUID.randomUUID());
		this.customer = this.wishlist.customer("ana@example.com");
		this.customerToken = this.tokens.token(this.customer.toString(), List.of("CUSTOMER"),
				this.wishlist.email(this.customer));
	}

	@AfterEach
	void tearDown() {
		clearAll();
	}

	private void clearAll() {
		this.wishlist.clear();
		this.catalog.clear();
	}

	private UUID product(String title, PublicationStatus status) {
		return this.catalog.product(title, this.publisher).status(status).insert();
	}

	// ---- US1 ----

	@Test
	@DisplayName("US1-1: PUT de un producto PUBLISHED → 204 y fila con added_at = reloj")
	void shouldAddPublishedProduct() {
		UUID product = product("Berserk 1", PublicationStatus.PUBLISHED);

		EntityExchangeResult<String> result = this.client.add(product, this.customerToken);

		assertThat(result.getStatus().value()).isEqualTo(204);
		assertThat(result.getResponseBody()).isNull();
		assertThat(this.wishlist.countItems(this.customer)).isEqualTo(1);
		assertThat(((java.sql.Timestamp) this.wishlist.item(this.customer, product).get("added_at")).toInstant())
			.isEqualTo(NOW);
	}

	@Test
	@DisplayName("US1-2: un segundo PUT → 204, una sola fila y el added_at original")
	void shouldBeIdempotentOnAdd() {
		UUID product = product("Berserk 1", PublicationStatus.PUBLISHED);
		this.client.add(product, this.customerToken);
		this.clock.set(NOW.plus(Duration.ofDays(1)));

		EntityExchangeResult<String> second = this.client.add(product, this.customerToken);

		assertThat(second.getStatus().value()).isEqualTo(204);
		assertThat(this.wishlist.countItems(this.customer)).isEqualTo(1);
		assertThat(((java.sql.Timestamp) this.wishlist.item(this.customer, product).get("added_at")).toInstant())
			.isEqualTo(NOW);
	}

	@Test
	@DisplayName("US1-3: DRAFT, UNPUBLISHED y un UUID aleatorio → 404 about:blank y ninguna fila")
	void shouldRejectUnavailableProducts() {
		List<UUID> candidates = List.of(product("Borrador", PublicationStatus.DRAFT),
				product("Despublicado", PublicationStatus.UNPUBLISHED), UUID.randomUUID());

		for (UUID candidate : candidates) {
			EntityExchangeResult<String> result = this.client.add(candidate, this.customerToken);

			assertProblemDetails(result, 404, WishlistClient.ITEMS_URI + "/" + candidate);
		}
		assertThat(this.wishlist.countItems(this.customer)).isZero();
	}

	@Test
	@DisplayName("US1-4: DELETE → 204 y sin fila; un segundo DELETE → 204")
	void shouldRemoveIdempotently() {
		UUID product = product("Berserk 1", PublicationStatus.PUBLISHED);
		this.client.add(product, this.customerToken);

		assertThat(this.client.remove(product, this.customerToken).getStatus().value()).isEqualTo(204);
		assertThat(this.wishlist.countItems(this.customer)).isZero();
		assertThat(this.client.remove(product, this.customerToken).getStatus().value()).isEqualTo(204);
	}

	@Test
	@DisplayName("US1-5: con 100 elementos un producto nuevo → 409 wishlist-full; uno que ya está → 204 (FR-003)")
	void shouldRejectWhenFullButAcceptWhatIsAlreadyThere() {
		this.wishlist.fill(this.customer, 99);
		UUID inList = product("En la lista", PublicationStatus.PUBLISHED);
		this.client.add(inList, this.customerToken);
		UUID extra = product("Extra", PublicationStatus.PUBLISHED);

		EntityExchangeResult<String> full = this.client.add(extra, this.customerToken);

		assertThat(full.getStatus().value()).isEqualTo(409);
		JsonNode body = json(full);
		assertThat(body.path("type").asString()).isEqualTo(FULL);
		assertThat(body.path("detail").asString()).isEqualTo("Tu lista de deseos está llena (máximo 100 productos).");
		assertThat(this.wishlist.countItems(this.customer)).isEqualTo(100);
		assertThat(this.client.add(inList, this.customerToken).getStatus().value()).isEqualTo(204);
		assertThat(this.wishlist.countItems(this.customer)).isEqualTo(100);
	}

	@Test
	@DisplayName("Edge: con 100 elementos DELETE → 204 y se libera un hueco")
	void shouldAllowRemovingWhenFull() {
		UUID product = product("En la lista", PublicationStatus.PUBLISHED);
		this.wishlist.fill(this.customer, 99);
		this.client.add(product, this.customerToken);

		assertThat(this.client.remove(product, this.customerToken).getStatus().value()).isEqualTo(204);

		assertThat(this.wishlist.countItems(this.customer)).isEqualTo(99);
	}

	@Test
	@DisplayName("FR-005: DELETE de un producto de la lista que ahora está UNPUBLISHED → 204")
	void shouldRemoveEvenIfProductIsNoLongerPublished() {
		UUID product = product("Se despublica", PublicationStatus.PUBLISHED);
		this.client.add(product, this.customerToken);
		this.jdbc.sql("UPDATE products SET status = 'UNPUBLISHED' WHERE id = :id").param("id", product).update();

		assertThat(this.client.remove(product, this.customerToken).getStatus().value()).isEqualTo(204);

		assertThat(this.wishlist.countItems(this.customer)).isZero();
	}

	// ---- US2 ----

	private UUID stocked(String title, PublicationStatus status, int quantity) {
		UUID id = product(title, status);
		this.inventory.stock(id, quantity, quantity == 0 ? 0 : 1);
		return id;
	}

	@Test
	@DisplayName("US2-1: la lista llega del más reciente al más antiguo con título, portada, precio entero, available y addedAt, sin unidades")
	void shouldListNewestFirstWithAvailability() {
		UUID withStock = stocked("Disponible", PublicationStatus.PUBLISHED, 5);
		UUID soldOut = stocked("Agotado", PublicationStatus.PUBLISHED, 0);
		this.wishlist.item(this.customer, withStock, NOW.minusSeconds(120));
		this.wishlist.item(this.customer, soldOut, NOW.minusSeconds(60));

		EntityExchangeResult<String> result = this.client.list("", this.customerToken);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode body = json(result);
		JsonNode content = body.path("content");
		assertThat(content).hasSize(2);
		assertThat(content.get(0).path("productId").asString()).isEqualTo(soldOut.toString());
		assertThat(content.get(0).path("title").asString()).isEqualTo("Agotado");
		assertThat(content.get(0).path("coverUrl").asString()).isEqualTo("https://covers.example/cover.jpg");
		assertThat(content.get(0).path("price").asLong()).isEqualTo(9990L);
		assertThat(content.get(0).path("available").asBoolean()).isFalse();
		assertThat(Instant.parse(content.get(0).path("addedAt").asString())).isEqualTo(NOW.minusSeconds(60));
		assertThat(content.get(1).path("productId").asString()).isEqualTo(withStock.toString());
		assertThat(content.get(1).path("available").asBoolean()).isTrue();
		assertThat(result.getResponseBody()).doesNotContain("quantity", "units", "stock");
		assertThat(body.path("page").path("totalElements").asLong()).isEqualTo(2);
	}

	@Test
	@DisplayName("punto 21: un producto en oferta vigente trae offer con salePrice, previousPrice y endsAt; sin oferta o con oferta vencida no trae offer")
	void shouldIncludeActiveOffer() {
		UUID onSale = stocked("En oferta", PublicationStatus.PUBLISHED, 5);
		UUID regular = stocked("Normal", PublicationStatus.PUBLISHED, 5);
		UUID expired = stocked("Vencida", PublicationStatus.PUBLISHED, 5);
		Instant endsAt = NOW.plusSeconds(86_400);
		offer(onSale, 7990, 9990, NOW.minusSeconds(3_600), endsAt);
		offer(expired, 5000, 9990, NOW.minusSeconds(7_200), NOW.minusSeconds(3_600));
		this.wishlist.item(this.customer, onSale, NOW.minusSeconds(180));
		this.wishlist.item(this.customer, regular, NOW.minusSeconds(120));
		this.wishlist.item(this.customer, expired, NOW.minusSeconds(60));

		JsonNode content = json(this.client.list("", this.customerToken)).path("content");

		JsonNode expiredItem = content.get(0);
		JsonNode regularItem = content.get(1);
		JsonNode onSaleItem = content.get(2);
		assertThat(onSaleItem.path("productId").asString()).isEqualTo(onSale.toString());
		assertThat(onSaleItem.path("price").asLong()).isEqualTo(7990L);
		assertThat(onSaleItem.path("offer").path("salePrice").asLong()).isEqualTo(7990L);
		assertThat(onSaleItem.path("offer").path("previousPrice").asLong()).isEqualTo(9990L);
		assertThat(Instant.parse(onSaleItem.path("offer").path("endsAt").asString())).isEqualTo(endsAt);
		assertThat(regularItem.path("price").asLong()).isEqualTo(9990L);
		assertThat(regularItem.has("offer")).isFalse();
		assertThat(expiredItem.path("price").asLong()).isEqualTo(9990L);
		assertThat(expiredItem.has("offer")).isFalse();
	}

	@Test
	@DisplayName("punto 21: un producto UNPUBLISHED con oferta vigente no trae price ni offer")
	void shouldOmitOfferWhenProductIsNotPublished() {
		UUID product = stocked("Despublicado en oferta", PublicationStatus.UNPUBLISHED, 3);
		offer(product, 7990, 9990, NOW.minusSeconds(3_600), NOW.plusSeconds(86_400));
		this.wishlist.item(this.customer, product, NOW);

		JsonNode item = json(this.client.list("", this.customerToken)).path("content").get(0);

		assertThat(item.has("price")).isFalse();
		assertThat(item.has("offer")).isFalse();
	}

	private void offer(UUID product, long sale, long previous, Instant starts, Instant ends) {
		this.jdbc.sql("""
				INSERT INTO product_offers (id, product_id, sale_price, previous_price, starts_at, ends_at, created_at,
				  updated_at) VALUES (:id, :product, :sale, :previous, :starts, :ends, now(), now())""")
			.param("id", UUID.randomUUID())
			.param("product", product)
			.param("sale", sale)
			.param("previous", previous)
			.param("starts", java.sql.Timestamp.from(starts))
			.param("ends", java.sql.Timestamp.from(ends))
			.update();
	}

	@Test
	@DisplayName("US2-2 y US2-3: un producto UNPUBLISHED sigue en la lista, no disponible y sin price; al volver a PUBLISHED reaparece con precio y título nuevo")
	void shouldReflectCurrentProductState() {
		UUID product = stocked("Antes", PublicationStatus.UNPUBLISHED, 3);
		this.wishlist.item(this.customer, product, NOW);

		JsonNode unpublished = json(this.client.list("", this.customerToken)).path("content").get(0);

		assertThat(unpublished.path("available").asBoolean()).isFalse();
		assertThat(unpublished.has("price")).isFalse();
		this.jdbc.sql("UPDATE products SET status = 'PUBLISHED', title = 'Después' WHERE id = :id")
			.param("id", product)
			.update();

		JsonNode republished = json(this.client.list("", this.customerToken)).path("content").get(0);

		assertThat(republished.path("title").asString()).isEqualTo("Después");
		assertThat(republished.path("price").asLong()).isEqualTo(9990L);
		assertThat(republished.path("available").asBoolean()).isTrue();
	}

	@Test
	@DisplayName("US2-4: wishlist-product-ids devuelve solo los que están en la lista, sea cual sea su estado")
	void shouldReturnWishlistedSubset() {
		UUID inList = product("En la lista", PublicationStatus.PUBLISHED);
		UUID unpublished = product("Despublicado", PublicationStatus.UNPUBLISHED);
		UUID notInList = product("Fuera", PublicationStatus.PUBLISHED);
		this.wishlist.item(this.customer, inList, NOW);
		this.wishlist.item(this.customer, unpublished, NOW);

		JsonNode ids = json(this.client.productIds("productId=" + inList + "&productId=" + notInList + "&productId="
				+ UUID.randomUUID() + "&productId=" + unpublished, this.customerToken))
			.path("productIds");

		assertThat(ids).hasSize(2);
		assertThat(List.of(ids.get(0).asString(), ids.get(1).asString()))
			.containsExactlyInAnyOrder(inList.toString(), unpublished.toString());
	}

	@Test
	@DisplayName("US2-5: con la lista vacía responde content [] y totalElements 0")
	void shouldReturnEmptyPage() {
		JsonNode body = json(this.client.list("", this.customerToken));

		assertThat(body.path("content")).isEmpty();
		assertThat(body.path("page").path("totalElements").asLong()).isZero();
	}

	@Test
	@DisplayName("US2-6: wishlist-product-ids sin productId, con 101 o con un valor que no es UUID → 400")
	void shouldRejectInvalidProductIds() {
		EntityExchangeResult<String> missing = this.client.productIds("", this.customerToken);
		assertThat(missing.getStatus().value()).isEqualTo(400);
		assertThat(json(missing).path("errors").get(0).path("field").asString()).isEqualTo("productId");

		String tooMany = String.join("&", java.util.stream.Stream.generate(() -> "productId=" + UUID.randomUUID())
			.limit(101)
			.toList());
		EntityExchangeResult<String> over = this.client.productIds(tooMany, this.customerToken);
		assertThat(over.getStatus().value()).isEqualTo(400);
		assertThat(json(over).path("errors").get(0).path("field").asString()).isEqualTo("productId");

		assertThat(this.client.productIds("productId=abc", this.customerToken).getStatus().value()).isEqualTo(400);
	}

	@Test
	@DisplayName("Paginación: size=1&page=1 devuelve el segundo elemento y size=101 → 400 en size")
	void shouldPaginate() {
		UUID first = product("Primero", PublicationStatus.PUBLISHED);
		UUID second = product("Segundo", PublicationStatus.PUBLISHED);
		this.wishlist.item(this.customer, first, NOW.minusSeconds(10));
		this.wishlist.item(this.customer, second, NOW.minusSeconds(20));

		JsonNode page = json(this.client.list("size=1&page=1", this.customerToken));

		assertThat(page.path("content")).hasSize(1);
		assertThat(page.path("content").get(0).path("productId").asString()).isEqualTo(second.toString());
		assertThat(page.path("page").path("totalPages").asInt()).isEqualTo(2);
		EntityExchangeResult<String> tooBig = this.client.list("size=101", this.customerToken);
		assertThat(tooBig.getStatus().value()).isEqualTo(400);
		assertThat(json(tooBig).path("errors").get(0).path("field").asString()).isEqualTo("size");
	}

}
