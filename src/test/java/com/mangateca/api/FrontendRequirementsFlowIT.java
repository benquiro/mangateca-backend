package com.mangateca.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Recorrido integral HTTP de los 18 requisitos de frontend-backend contra la semilla completa, seguridad JWT real,
 * PostgreSQL y Redis (P1 tienda, P2 contacto y administracion, P3 boletin).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = { "mangateca.seed.enabled=true", "mangateca.requirements.flow-it=true" })
@AutoConfigureRestTestClient
@Import(TestcontainersConfiguration.class)
class FrontendRequirementsFlowIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final String SEED_PASSWORD = "Mangateca2026!";

	private static final String CUSTOMER_EMAIL = "cliente@mangateca.example";

	private static final String RETURN_CUSTOMER_EMAIL = "cliente14@example.com";

	private static final String ADMIN_EMAIL = "operaciones@mangateca.example";

	private static final String CLIENTE_DELIVERED_ORDER_ID = "5eed0000-0008-4000-8000-000000003007";

	private static final String OTHER_CUSTOMER_ORDER_ID = "5eed0000-0008-4000-8000-000000003008";

	private static final String PENDING_RETURN_ID = "5eed0000-0019-4000-8000-000000000001";

	private static final String GALLERY_PRODUCT_ID = "5eed0000-0005-4000-8000-000000003011";

	@Autowired
	private RestTestClient client;

	@Test
	@DisplayName("E2E P1-P3: todos los endpoints y flujos nuevos/actualizados responden end-to-end sobre la semilla")
	void shouldExecuteAll18RequirementsEndToEnd() {
		String customerToken = login(CUSTOMER_EMAIL);
		String returnCustomerToken = login(RETURN_CUSTOMER_EMAIL);
		String adminToken = login(ADMIN_EMAIL);

		// 1-3: Catalogo de series, filtros y tomos disponibles/ordenados
		JsonNode seriesPage = json(get("/api/v1/series?size=20", null));
		assertThat(seriesPage.path("content")).isNotEmpty();
		JsonNode firstSeries = seriesPage.path("content").get(0);
		String seriesId = firstSeries.path("id").asString();
		String seriesType = firstSeries.path("type").asString();
		String publisherId = firstSeries.path("publisher").path("id").asString();
		assertThat(firstSeries.path("volumeCount").asInt()).isPositive();
		assertThat(firstSeries.has("coverUrl")).isTrue();
		assertThat(firstSeries.has("nextVolume")).isTrue();
		assertThat(firstSeries.path("genres").isArray()).isTrue();
		assertThat(firstSeries.path("authors").isArray()).isTrue();

		JsonNode filteredSeries = json(
				get("/api/v1/series?type=" + seriesType + "&publisherId=" + publisherId, null));
		assertThat(filteredSeries.path("content"))
			.anySatisfy(item -> assertThat(item.path("id").asString()).isEqualTo(seriesId));

		JsonNode availableDesc = json(
				get("/api/v1/series/" + seriesId + "/volumes?available=true&sort=volumeNumber,desc", null));
		List<Integer> numbersDesc = new ArrayList<>();
		for (JsonNode volume : availableDesc.path("content")) {
			assertThat(volume.path("available").asBoolean()).isTrue();
			if (!volume.path("volumeNumber").isNull()) {
				numbersDesc.add(volume.path("volumeNumber").asInt());
			}
		}
		assertThat(numbersDesc).isSortedAccordingTo(Comparator.reverseOrder());

		// 4: Resenas con titulo opcional recortado y limpieza con blancos
		JsonNode reviewable = json(get("/api/v1/users/me/reviewable-products?size=10", customerToken)).path("content");
		String reviewId;
		String productIdForReview;
		if (!reviewable.isEmpty()) {
			productIdForReview = reviewable.get(0).path("productId").asString();
			EntityExchangeResult<String> createReview = postJson("/api/v1/users/me/reviews", customerToken,
					Map.of("productId", productIdForReview, "rating", 5, "title", "  Edicion de lujo  ", "comment",
							"Muy buena encuadernacion"));
			assertThat(createReview.getStatus().value()).isEqualTo(201);
			JsonNode createdBody = json(createReview);
			assertThat(createdBody.path("title").asString()).isEqualTo("Edicion de lujo");
			reviewId = createdBody.path("id").asString();
		}
		else {
			JsonNode firstMyReview = json(get("/api/v1/users/me/reviews?size=10", customerToken)).path("content")
				.get(0);
			reviewId = firstMyReview.path("id").asString();
			productIdForReview = firstMyReview.path("productId").asString();
			EntityExchangeResult<String> updated = putJson("/api/v1/users/me/reviews/" + reviewId, customerToken,
					Map.of("rating", 5, "title", "  Edicion de lujo  ", "comment", "Muy buena encuadernacion"));
			assertThat(updated.getStatus().value()).isEqualTo(200);
			assertThat(json(updated).path("title").asString()).isEqualTo("Edicion de lujo");
		}
		assertThat(json(get("/api/v1/products/" + productIdForReview + "/reviews?size=20", null)).path("content"))
			.anySatisfy(review -> assertThat(review.path("title").asString()).isEqualTo("Edicion de lujo"));
		assertThat(json(get("/api/v1/users/me/reviews?size=20", customerToken)).path("content"))
			.anySatisfy(review -> assertThat(review.path("title").asString()).isEqualTo("Edicion de lujo"));
		assertThat(json(get("/api/v1/admin/reviews?size=20", adminToken)).path("content"))
			.anySatisfy(review -> assertThat(review.path("title").asString()).isEqualTo("Edicion de lujo"));

		EntityExchangeResult<String> clearedTitle = putJson("/api/v1/users/me/reviews/" + reviewId, customerToken,
				Map.of("rating", 5, "title", "   ", "comment", "Muy buena encuadernacion"));
		assertThat(clearedTitle.getStatus().value()).isEqualTo(200);
		assertThat(json(clearedTitle).has("title")).isFalse();

		// 5-6: Contacto con subject enum, orderId validado por sesion y honeypot website
		EntityExchangeResult<String> foreignOrderContact = postJson("/api/v1/contact-messages", returnCustomerToken,
				Map.of("name", "Agustín", "email", RETURN_CUSTOMER_EMAIL, "subject", "ORDER", "orderId",
						OTHER_CUSTOMER_ORDER_ID, "message", "No es mi pedido"));
		assertThat(foreignOrderContact.getStatus().value()).isEqualTo(400);

		EntityExchangeResult<String> validContact = postJson("/api/v1/contact-messages", returnCustomerToken,
				Map.of("name", "Agustín", "email", RETURN_CUSTOMER_EMAIL, "subject", "ORDER", "orderId",
						CLIENTE_DELIVERED_ORDER_ID, "message", "Consulta legitima sobre mi entrega"));
		assertThat(validContact.getStatus().value()).isEqualTo(201);
		String validContactId = json(validContact).path("id").asString();

		EntityExchangeResult<String> spamContact = postJson("/api/v1/contact-messages", null,
				Map.of("name", "Bot", "email", "bot@spam.example", "subject", "OTHER", "message", "Compra enlaces",
						"website", "https://spam.example"));
		assertThat(spamContact.getStatus().value()).isEqualTo(201);

		JsonNode inboxOrder = json(get("/api/v1/admin/contact-messages?subject=ORDER&size=50", adminToken));
		assertThat(inboxOrder.path("content"))
			.anySatisfy(msg -> {
				assertThat(msg.path("id").asString()).isEqualTo(validContactId);
				assertThat(msg.path("subject").asString()).isEqualTo("ORDER");
				assertThat(msg.path("orderId").asString()).isEqualTo(CLIENTE_DELIVERED_ORDER_ID);
			});
		JsonNode inboxOther = json(get("/api/v1/admin/contact-messages?subject=OTHER&size=50", adminToken));
		assertThat(inboxOther.path("content"))
			.noneSatisfy(msg -> assertThat(msg.path("email").asString()).isEqualTo("bot@spam.example"));

		// 7-8 y 14: Productos y clasificaciones en administracion
		JsonNode adminProductsDesc = json(get("/api/v1/admin/products?sort=stock,desc&size=20", adminToken));
		List<Integer> stocks = new ArrayList<>();
		for (JsonNode p : adminProductsDesc.path("content")) {
			stocks.add(p.path("stockQuantity").asInt());
			assertThat(p.hasNonNull("publisher")).isTrue();
			assertThat(p.has("offer")).isTrue();
		}
		assertThat(stocks).isSortedAccordingTo(Comparator.reverseOrder());

		JsonNode adminProductDetail = json(get("/api/v1/admin/products/" + GALLERY_PRODUCT_ID, adminToken));
		assertThat(adminProductDetail.path("images")).hasSize(3);
		assertThat(adminProductDetail.has("offer")).isTrue();

		assertThat(json(get("/api/v1/admin/genres?size=10", adminToken)).path("content").get(0).has("productCount"))
			.isTrue();
		assertThat(json(get("/api/v1/admin/authors?size=10", adminToken)).path("content").get(0).has("productCount"))
			.isTrue();
		assertThat(json(get("/api/v1/admin/publishers?size=10", adminToken)).path("content").get(0).has("productCount"))
			.isTrue();
		JsonNode adminSeries = json(get("/api/v1/admin/series?size=10", adminToken)).path("content").get(0);
		assertThat(adminSeries.has("productCount")).isTrue();
		assertThat(adminSeries.has("volumeCount")).isTrue();
		assertThat(adminSeries.has("genres")).isTrue();

		// 9: Inventario lastMovementAt y totalUnits
		JsonNode stockLevels = json(get("/api/v1/admin/stock-levels?size=50", adminToken));
		assertThat(stockLevels.path("content")).isNotEmpty();
		assertThat(stockLevels.path("content")).anySatisfy(item -> assertThat(item.has("lastMovementAt")).isTrue());
		EntityExchangeResult<String> lowStockRes = get("/api/v1/admin/reports/low-stock-products", adminToken);
		assertThat(lowStockRes.getStatus().value()).isEqualTo(200);
		JsonNode lowStock = json(lowStockRes);
		assertThat(lowStock.path("totalUnits").asLong()).isPositive();

		// 10-13: Pedidos admin, devoluciones (sin leak en cliente) y auditoria RETURN_STATUS + resource.label
		JsonNode adminOrders = json(get("/api/v1/admin/orders?size=20", adminToken));
		assertThat(adminOrders.path("content").get(0).path("customerName").asString()).isNotBlank();
		assertThat(adminOrders.path("content").get(0).has("cancellationReason")).isTrue();

		JsonNode adminOrderDetail = json(get("/api/v1/admin/orders/" + OTHER_CUSTOMER_ORDER_ID, adminToken));
		assertThat(adminOrderDetail.path("customerName").asString()).isNotBlank();
		assertThat(adminOrderDetail.path("customerOrderCount").asLong()).isGreaterThanOrEqualTo(1L);

		// Cliente consulta su orden: no debe recibir decidedBy ni customer
		JsonNode ownOrderCustomer = json(get("/api/v1/orders/" + CLIENTE_DELIVERED_ORDER_ID, returnCustomerToken));
		EntityExchangeResult<String> customerReturn = postJson(
				"/api/v1/orders/" + CLIENTE_DELIVERED_ORDER_ID + "/return-requests", returnCustomerToken,
				Map.of("reason", "DAMAGED", "comment", "Esquina golpeada", "lines",
						List.of(Map.of("orderLineId", ownOrderCustomer.path("lines").get(0).path("id").asString(),
								"quantity", 1))));
		assertThat(customerReturn.getStatus().value()).isEqualTo(201);
		assertThat(json(customerReturn).path("customer").isNull()).isTrue();
		assertThat(json(customerReturn).path("decidedBy").isNull()).isTrue();

		// Admin decide una devolucion pendiente y consulta auditoria RETURN_STATUS + resource.label
		EntityExchangeResult<String> decision = putJson(
				"/api/v1/admin/return-requests/" + PENDING_RETURN_ID + "/status", adminToken,
				Map.of("status", "ACCEPTED", "comment", "Aprobada en flujo E2E"));
		assertThat(decision.getStatus().value()).isEqualTo(200);
		JsonNode decidedAdmin = json(decision);
		assertThat(decidedAdmin.path("decidedBy").asString()).isEqualTo(ADMIN_EMAIL);
		assertThat(decidedAdmin.path("customer").path("id").asString()).isNotBlank();
		assertThat(decidedAdmin.path("deliveredAt").asString()).isNotBlank();

		JsonNode returnAudits = json(get("/api/v1/admin/audit-entries?changeType=RETURN_STATUS&size=10", adminToken));
		assertThat(returnAudits.path("content")).isNotEmpty();
		JsonNode latestReturnAudit = returnAudits.path("content").get(0);
		assertThat(latestReturnAudit.path("resource").path("type").asString()).isEqualTo("ORDER");
		assertThat(latestReturnAudit.path("resource").path("label").asString()).isNotBlank();

		// 15-18: Boletin admin (listado filtrado, summary y export CSV)
		JsonNode activeSubs = json(
				get("/api/v1/admin/newsletter-subscriptions?status=ACTIVE&size=20", adminToken));
		assertThat(activeSubs.path("content")).isNotEmpty();
		assertThat(activeSubs.path("content").get(0).path("status").asString()).isEqualTo("ACTIVE");
		assertThat(activeSubs.path("content").get(0).hasNonNull("createdAt")).isTrue();
		assertThat(activeSubs.path("content").get(0).has("unsubscribedAt")).isTrue();

		JsonNode summary = json(get("/api/v1/admin/newsletter-subscriptions/summary", adminToken));
		assertThat(summary.path("activeCount").asLong()).isGreaterThanOrEqualTo(1L);
		assertThat(summary.path("signupsLast30Days").asLong()).isGreaterThanOrEqualTo(1L);
		assertThat(summary.path("unsubscribesLast30Days").asLong()).isGreaterThanOrEqualTo(1L);

		EntityExchangeResult<String> csv = get("/api/v1/admin/newsletter-subscriptions/export", adminToken);
		assertThat(csv.getStatus().value()).isEqualTo(200);
		assertThat(csv.getResponseHeaders().getContentType().toString()).contains("text/csv");
		assertThat(csv.getResponseHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION)).contains("attachment");
		assertThat(csv.getResponseBody()).contains("confirmada@boletin.example")
			.doesNotContain("pendiente@boletin.example");
	}

	private String login(String email) {
		EntityExchangeResult<String> res = postJson("/api/v1/auth/login", null,
				Map.of("email", email, "password", SEED_PASSWORD));
		assertThat(res.getStatus().value()).isEqualTo(200);
		String token = json(res).path("access_token").asString();
		assertThat(token).isNotBlank();
		return token;
	}

	private EntityExchangeResult<String> get(String uri, String token) {
		RestTestClient.RequestHeadersSpec<?> spec = this.client.get().uri(uri);
		if (token != null) {
			spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
		}
		return spec.exchange().expectBody(String.class).returnResult();
	}

	private EntityExchangeResult<String> postJson(String uri, String token, Object body) {
		RestTestClient.RequestBodySpec spec = this.client.post().uri(uri).contentType(MediaType.APPLICATION_JSON);
		if (token != null) {
			spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
		}
		return spec.body(MAPPER.writeValueAsString(body)).exchange().expectBody(String.class).returnResult();
	}

	private EntityExchangeResult<String> putJson(String uri, String token, Object body) {
		RestTestClient.RequestBodySpec spec = this.client.put().uri(uri).contentType(MediaType.APPLICATION_JSON);
		if (token != null) {
			spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
		}
		return spec.body(MAPPER.writeValueAsString(body)).exchange().expectBody(String.class).returnResult();
	}

	private static JsonNode json(EntityExchangeResult<String> result) {
		return MAPPER.readTree(result.getResponseBody());
	}

}
