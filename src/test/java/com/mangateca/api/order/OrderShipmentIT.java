package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;

/** US2 (029): despacho con transportista, guía, validaciones, orden de comprobaciones y concurrencia (FR-009..FR-014, FR-027, SC-004). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class OrderShipmentIT {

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

	private UUID adminId;

	private String adminToken;

	@BeforeEach
	void setUp() {
		this.mutableClock.set(SHIPPED_AT);
		this.client = new OrderClient(this.restClient);
		this.orders = new OrderTestData(this.jdbc);
		this.orders.clear();
		this.jdbc.sql("DELETE FROM admin_audit_entries").update();
		this.adminId = UUID.randomUUID();
		this.adminToken = this.tokens.token(this.adminId.toString(), List.of("ADMIN"), "admin@example.com");
	}

	@Test
	@DisplayName("US2-1 y US2-5: despachar PAID guarda transportista, guía recortada, fecha, nota, auditorías y se conserva en DELIVERED")
	void shouldShipPaidOrderAndPreserveShipmentOnDelivered() {
		UUID orderId = seededOrder(OrderStatus.PAID);

		EntityExchangeResult<String> shipped = this.client.adminShip(orderId, "CHILEXPRESS", " 99123456789 ",
				"Caja 2 de 2", this.adminToken);

		assertThat(shipped.getStatus().value()).isEqualTo(200);
		JsonNode body = json(shipped);
		assertThat(body.path("status").asString()).isEqualTo("SHIPPED");
		JsonNode shipment = body.path("shipment");
		assertThat(shipment.path("carrier").asString()).isEqualTo("CHILEXPRESS");
		assertThat(shipment.path("carrierName").asString()).isEqualTo("Chilexpress");
		assertThat(shipment.path("trackingNumber").asString()).isEqualTo("99123456789");
		assertThat(Instant.parse(shipment.path("shippedAt").asString())).isEqualTo(SHIPPED_AT);
		assertThat(shipment.path("trackingUrl").asString()).contains("99123456789").startsWith("https://");
		assertThat(body.path("statusHistory").get(2).path("note").asString()).isEqualTo("Caja 2 de 2");

		Map<String, Object> dbRow = this.jdbc
			.sql("SELECT shipment_carrier, shipment_tracking_number, shipped_at FROM orders WHERE id = :id")
			.param("id", orderId)
			.query()
			.singleRow();
		assertThat(dbRow.get("shipment_carrier")).isEqualTo("CHILEXPRESS");
		assertThat(dbRow.get("shipment_tracking_number")).isEqualTo("99123456789");
		assertThat(((java.sql.Timestamp) dbRow.get("shipped_at")).toInstant()).isEqualTo(SHIPPED_AT);

		List<Map<String, Object>> audits = this.jdbc
			.sql("SELECT * FROM admin_audit_entries WHERE resource_id = :id ORDER BY change_type")
			.param("id", orderId)
			.query()
			.listOfRows();
		assertThat(audits).hasSize(2);
		assertThat(audits).anySatisfy(a -> {
			assertThat(a.get("change_type")).isEqualTo("ORDER_SHIPMENT");
			assertThat(a.get("previous_value")).isNull();
			assertThat(a.get("new_value")).isEqualTo("CHILEXPRESS 99123456789");
			assertThat(a.get("actor_id")).isEqualTo(this.adminId);
		});
		assertThat(audits).anySatisfy(a -> {
			assertThat(a.get("change_type")).isEqualTo("ORDER_STATUS");
			assertThat(a.get("previous_value")).isEqualTo("PAID");
			assertThat(a.get("new_value")).isEqualTo("SHIPPED");
			assertThat(a.get("note")).isEqualTo("Caja 2 de 2");
		});

		this.mutableClock.advance(Duration.ofHours(4));
		EntityExchangeResult<String> delivered = this.client.adminChangeStatus(orderId, "DELIVERED", this.adminToken);
		assertThat(delivered.getStatus().value()).isEqualTo(200);
		JsonNode deliveredBody = json(delivered);
		assertThat(deliveredBody.path("status").asString()).isEqualTo("DELIVERED");
		assertThat(deliveredBody.path("shipment")).isEqualTo(shipment);
	}

	@Test
	@DisplayName("US2-2: SHIPPED sin carrier o sin trackingNumber responde 400 en el campo sin modificar orden ni auditar")
	void shouldRejectMissingCarrierOrTrackingNumberOnShipped() {
		UUID orderId = seededOrder(OrderStatus.PAID);

		EntityExchangeResult<String> missingTracking = this.client.adminUpdateStatus(orderId,
				"{\"status\":\"SHIPPED\",\"carrier\":\"STARKEN\"}", this.adminToken);
		assertFieldError(missingTracking, "trackingNumber");

		EntityExchangeResult<String> missingCarrier = this.client.adminUpdateStatus(orderId,
				"{\"status\":\"SHIPPED\",\"trackingNumber\":\"ST-998877\"}", this.adminToken);
		assertFieldError(missingCarrier, "carrier");

		assertThat(this.orders.status(orderId)).isEqualTo("PAID");
		assertThat(shipmentRow(orderId).get("shipment_carrier")).isNull();
		assertThat(auditCount(orderId)).isZero();
	}

	@ParameterizedTest(name = "{0}")
	@CsvSource({ "carrier inválido,'{\"status\":\"SHIPPED\",\"carrier\":\"DHL\",\"trackingNumber\":\"99123456789\"}',carrier",
			"guía corta,'{\"status\":\"SHIPPED\",\"carrier\":\"CHILEXPRESS\",\"trackingNumber\":\"ab\"}',trackingNumber",
			"DELIVERED con carrier,'{\"status\":\"DELIVERED\",\"carrier\":\"STARKEN\"}',carrier",
			"CANCELLED con tracking,'{\"status\":\"CANCELLED\",\"expectedStatus\":\"PAID\",\"note\":\"Motivo\",\"trackingNumber\":\"9912345\"}',trackingNumber" })
	@DisplayName("US2-3 y FR-009: valores inválidos o campos de envío en DELIVERED/CANCELLED responden 400")
	void shouldRejectInvalidShipmentInputsWith400(String scenario, String body, String field) {
		UUID orderId = seededOrder(OrderStatus.PAID);

		EntityExchangeResult<String> result = this.client.adminUpdateStatus(orderId, body, this.adminToken);

		assertFieldError(result, field);
		assertThat(this.orders.status(orderId)).isEqualTo("PAID");
		assertThat(shipmentRow(orderId).get("shipment_carrier")).isNull();
	}

	@ParameterizedTest
	@EnumSource(value = OrderStatus.class, names = { "PENDING_PAYMENT", "SHIPPED", "DELIVERED", "CANCELLED" })
	@DisplayName("US2-4: despachar fuera de PAID responde 409 order-status-conflict sin cambios ni auditoría")
	void shouldRejectShipOutsidePaidWith409(OrderStatus initialStatus) {
		UUID orderId = seededOrder(initialStatus);

		EntityExchangeResult<String> result = this.client.adminShip(orderId, "BLUE_EXPRESS", "BE-12345",
				this.adminToken);

		assertThat(result.getStatus().value()).isEqualTo(409);
		assertThat(json(result).path("type").asString()).isEqualTo("urn:mangateca:problem:order-status-conflict");
		assertThat(this.orders.status(orderId)).isEqualTo(initialStatus.name());
		assertThat(shipmentRow(orderId).get("shipment_carrier")).isNull();
		assertThat(auditCount(orderId)).isZero();
	}

	@Test
	@DisplayName("FR-013: orden inexistente responde 400 con cuerpo inválido y 404 con cuerpo válido")
	void shouldValidateBodyBeforeNotFoundOnUnknownOrder() {
		UUID missingId = UUID.randomUUID();

		EntityExchangeResult<String> badBody = this.client.adminUpdateStatus(missingId, "{\"status\":\"SHIPPED\"}",
				this.adminToken);
		assertThat(badBody.getStatus().value()).isEqualTo(400);

		EntityExchangeResult<String> validBody = this.client.adminShip(missingId, "CORREOS_CHILE", "CC-998877",
				this.adminToken);
		assertThat(validBody.getStatus().value()).isEqualTo(404);
	}

	@Test
	@DisplayName("Borde: despachos concurrentes sobre una orden PAID → un 200 y un 409 con una única auditoría")
	void shouldAllowOnlyOneConcurrentDispatch() throws Exception {
		UUID orderId = seededOrder(OrderStatus.PAID);
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch go = new CountDownLatch(1);
		List<Integer> statuses = new ArrayList<>();
		try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
			Future<Integer> first = pool.submit(() -> {
				ready.countDown();
				go.await();
				return this.client.adminShip(orderId, "CHILEXPRESS", "CH-1111", this.adminToken).getStatus().value();
			});
			Future<Integer> second = pool.submit(() -> {
				ready.countDown();
				go.await();
				return this.client.adminShip(orderId, "STARKEN", "ST-2222", this.adminToken).getStatus().value();
			});
			ready.await();
			go.countDown();
			statuses.add(first.get());
			statuses.add(second.get());
		}

		assertThat(statuses).containsExactlyInAnyOrder(200, 409);
		assertThat(this.orders.status(orderId)).isEqualTo("SHIPPED");
		assertThat(auditCount(orderId, "ORDER_SHIPMENT")).isEqualTo(1);
	}

	private UUID seededOrder(OrderStatus status) {
		UUID product = UUID.randomUUID();
		return this.orders.order(UUID.randomUUID(), "cliente@example.com", status, CREATED, CREATED, Map.of(product, 1),
				Map.of(product, 10_000L), Map.of(), 3_990L);
	}

	private Map<String, Object> shipmentRow(UUID orderId) {
		return this.jdbc
			.sql("SELECT shipment_carrier, shipment_tracking_number, shipped_at FROM orders WHERE id = :id")
			.param("id", orderId)
			.query()
			.singleRow();
	}

	private long auditCount(UUID orderId) {
		return this.jdbc.sql("SELECT count(*) FROM admin_audit_entries WHERE resource_id = :id")
			.param("id", orderId)
			.query(Long.class)
			.single();
	}

	private long auditCount(UUID orderId, String changeType) {
		return this.jdbc
			.sql("SELECT count(*) FROM admin_audit_entries WHERE resource_id = :id AND change_type = :type")
			.param("id", orderId)
			.param("type", changeType)
			.query(Long.class)
			.single();
	}

	private static void assertFieldError(EntityExchangeResult<String> result, String field) {
		assertThat(result.getStatus().value()).isEqualTo(400);
		assertThat(json(result).path("errors")).anySatisfy(err -> assertThat(err.path("field").asString())
			.isEqualTo(field));
	}

}
