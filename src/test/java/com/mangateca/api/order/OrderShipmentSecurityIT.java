package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.ProblemDetailsAssertions;
import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

/**
 * Seguridad de envío y seguimiento (US3-4, FR-017, FR-026): otro cliente recibe 404 indistinguible en órdenes
 * enviadas; despachar y corregir exigen rol ADMIN (403 CUSTOMER, 401 sin token) sin cambios en BD.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class OrderShipmentSecurityIT {

	private static final Instant CREATED = Instant.parse("2026-11-14T10:00:00Z");

	private static final Instant SHIPPED_AT = Instant.parse("2026-11-14T12:00:00Z");

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MutableClock mutableClock;

	private OrderClient client;

	private OrderTestData orders;

	private UUID ownerId;

	private String ownerToken;

	private String otherCustomerToken;

	private String adminToken;

	@BeforeEach
	void setUp() {
		this.mutableClock.set(SHIPPED_AT);
		this.client = new OrderClient(this.restClient);
		this.orders = new OrderTestData(this.jdbc);
		this.orders.clear();
		this.jdbc.sql("DELETE FROM admin_audit_entries").update();
		this.ownerId = UUID.randomUUID();
		this.ownerToken = this.tokens.token(this.ownerId.toString(), List.of("CUSTOMER"), "owner@example.com");
		this.otherCustomerToken = this.tokens.token(UUID.randomUUID().toString(), List.of("CUSTOMER"),
				"other@example.com");
		this.adminToken = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "admin@example.com");
	}

	@Test
	@DisplayName("US3-4: otro cliente consulta una orden ajena SHIPPED → 404 igual al de orden inexistente y sin datos de despacho")
	void shouldReturnIndistinguishableNotFoundForForeignShippedOrder() {
		UUID product = UUID.randomUUID();
		UUID shippedOrder = this.orders.order(this.ownerId, "owner@example.com", OrderStatus.PAID, CREATED, CREATED,
				Map.of(product, 1), Map.of(product, 12_000L), Map.of(), 3_990L);
		assertThat(this.client.adminShip(shippedOrder, "CHILEXPRESS", "CHX-SECRET-99", this.adminToken)
			.getStatus()
			.value()).isEqualTo(200);

		EntityExchangeResult<String> foreign = this.client.get(shippedOrder, this.otherCustomerToken);
		EntityExchangeResult<String> missing = this.client.get(UUID.randomUUID(), this.otherCustomerToken);

		assertThat(foreign.getStatus().value()).isEqualTo(404);
		assertThat(missing.getStatus().value()).isEqualTo(404);
		ProblemDetailsAssertions.assertProblemDetails(foreign, 404, "/api/v1/orders/" + shippedOrder);
		assertThat(json(foreign).path("type")).isEqualTo(json(missing).path("type"));
		assertThat(json(foreign).path("title")).isEqualTo(json(missing).path("title"));
		assertThat(json(foreign).path("detail")).isEqualTo(json(missing).path("detail"));
		assertThat(foreign.getResponseBody()).doesNotContain("CHILEXPRESS").doesNotContain("CHX-SECRET-99");
		assertThat(this.client.get(shippedOrder, this.ownerToken).getStatus().value()).isEqualTo(200);
	}

	@Test
	@DisplayName("FR-026: PUT /status SHIPPED requiere ADMIN (CUSTOMER → 403, sin token → 401) sin cambios en BD")
	void shouldRejectNonAdminDispatchWithoutSideEffects() {
		UUID product = UUID.randomUUID();
		UUID orderId = this.orders.order(this.ownerId, "owner@example.com", OrderStatus.PAID, CREATED, CREATED,
				Map.of(product, 1), Map.of(product, 12_000L), Map.of(), 3_990L);
		int historyBefore = this.orders.statusChanges(orderId).size();

		assertForbiddenAndUntouched(this.client.adminShip(orderId, "CHILEXPRESS", "CHX-1111", this.otherCustomerToken),
				403, orderId, historyBefore, "PAID");
		assertForbiddenAndUntouched(
				putStatus(orderId, "{\"status\":\"SHIPPED\",\"carrier\":\"CHILEXPRESS\",\"trackingNumber\":\"CHX-1111\"}",
						null),
				401, orderId, historyBefore, "PAID");
	}

	@Test
	@DisplayName("FR-026: PUT /shipment requiere ADMIN (CUSTOMER → 403, sin token → 401) sin cambios en BD")
	void shouldRejectNonAdminShipmentCorrectionWithoutSideEffects() {
		UUID product = UUID.randomUUID();
		UUID orderId = this.orders.order(this.ownerId, "owner@example.com", OrderStatus.PAID, CREATED, CREATED,
				Map.of(product, 1), Map.of(product, 12_000L), Map.of(), 3_990L);
		assertThat(this.client.adminShip(orderId, "CHILEXPRESS", "CHX-1111", this.adminToken).getStatus().value())
			.isEqualTo(200);
		int historyBefore = this.orders.statusChanges(orderId).size();

		assertCorrectionForbidden(this.client.adminCorrectShipment(orderId, "STARKEN", "STK-9999",
				this.otherCustomerToken), 403, orderId, historyBefore);
		assertCorrectionForbidden(this.client.adminCorrectShipment(orderId, "STARKEN", "STK-9999", null), 401, orderId,
				historyBefore);
	}

	private void assertCorrectionForbidden(EntityExchangeResult<String> result, int expectedStatus, UUID orderId,
			int historyBefore) {
		assertThat(result.getStatus().value()).isEqualTo(expectedStatus);
		assertThat(this.orders.status(orderId)).isEqualTo("SHIPPED");
		assertThat(this.orders.statusChanges(orderId)).hasSize(historyBefore);
		assertThat(this.jdbc.sql("SELECT shipment_tracking_number FROM orders WHERE id = :id")
			.param("id", orderId)
			.query(String.class)
			.single()).isEqualTo("CHX-1111");
		assertThat(this.jdbc.sql("SELECT count(*) FROM shipment_corrections WHERE order_id = :id")
			.param("id", orderId)
			.query(Long.class)
			.single()).isZero();
	}

	private EntityExchangeResult<String> putStatus(UUID orderId, String body, @Nullable String token) {
		RestTestClient.RequestBodySpec request = this.restClient.put()
			.uri("/api/v1/admin/orders/" + orderId + "/status")
			.contentType(MediaType.APPLICATION_JSON);
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return request.body(body).exchange().returnResult(String.class);
	}

	private void assertForbiddenAndUntouched(EntityExchangeResult<String> result, int expectedStatus, UUID orderId,
			int historyBefore, String expectedOrderStatus) {
		assertThat(result.getStatus().value()).isEqualTo(expectedStatus);
		assertThat(this.orders.status(orderId)).isEqualTo(expectedOrderStatus);
		assertThat(this.orders.statusChanges(orderId)).hasSize(historyBefore);
		assertThat(this.jdbc.sql("SELECT shipment_carrier FROM orders WHERE id = :id")
			.param("id", orderId)
			.query(String.class)
			.optional()).isEmpty();
		assertThat(this.jdbc.sql("SELECT count(*) FROM admin_audit_entries WHERE resource_id = :id")
			.param("id", orderId)
			.query(Long.class)
			.single()).isZero();
	}

}
