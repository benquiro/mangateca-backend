package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.mail.support.RecordingMailSender;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import jakarta.mail.internet.MimeMessage;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.awaitility.Awaitility;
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

/**
 * US5 (029): corrección del despacho sobre orden SHIPPED con historial inmutable, auditoría, correo y validaciones
 * (FR-022..FR-025, FR-027).
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class ShipmentCorrectionIT {

	private static final Instant CREATED = Instant.parse("2026-11-14T10:00:00Z");

	private static final Instant SHIPPED_AT = Instant.parse("2026-11-14T12:00:00Z");

	private static final String ADMIN_X_EMAIL = "admin-x@example.com";

	private static final String ADMIN_Y_EMAIL = "admin-y@example.com";

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MutableClock mutableClock;

	@Autowired
	private RecordingMailSender mailSender;

	private OrderClient client;

	private OrderTestData orders;

	private UUID customerId;

	private String customerToken;

	private UUID adminXId;

	private String adminXToken;

	private UUID adminYId;

	private String adminYToken;

	@BeforeEach
	void setUp() {
		this.mutableClock.set(SHIPPED_AT);
		this.mailSender.clear();
		this.client = new OrderClient(this.restClient);
		this.orders = new OrderTestData(this.jdbc);
		this.orders.clear();
		this.jdbc.sql("DELETE FROM admin_audit_entries").update();
		this.customerId = UUID.randomUUID();
		this.customerToken = this.tokens.token(this.customerId.toString(), List.of("CUSTOMER"), "cliente@example.com");
		this.adminXId = UUID.randomUUID();
		this.adminXToken = this.tokens.token(this.adminXId.toString(), List.of("ADMIN"), ADMIN_X_EMAIL);
		this.adminYId = UUID.randomUUID();
		this.adminYToken = this.tokens.token(this.adminYId.toString(), List.of("ADMIN"), ADMIN_Y_EMAIL);
	}

	@Test
	@DisplayName("US5-1 y US5-2: corregir despacho guarda nuevos datos, conserva shippedAt, registra historial y auditoría, y envía correo")
	void shouldCorrectShipmentWithHistoryAuditAndEmail() throws Exception {
		UUID orderId = shippedOrder("CHILEXPRESS", "CHX-1001");
		this.mailSender.awaitMessages(1);
		this.mailSender.clear();
		Instant firstCorrectionAt = SHIPPED_AT.plus(Duration.ofMinutes(10));
		this.mutableClock.set(firstCorrectionAt);

		EntityExchangeResult<String> corrected = this.client.adminCorrectShipment(orderId, "STARKEN", " STK-2002 ",
				this.adminYToken);

		assertThat(corrected.getStatus().value()).isEqualTo(200);
		JsonNode body = json(corrected);
		assertThat(body.path("shippingCost").asLong()).isEqualTo(3_990L);
		assertThat(body.path("shipment").path("carrier").asString()).isEqualTo("STARKEN");
		assertThat(body.path("shipment").path("carrierName").asString()).isEqualTo("Starken");
		assertThat(body.path("shipment").path("trackingNumber").asString()).isEqualTo("STK-2002");
		assertThat(Instant.parse(body.path("shipment").path("shippedAt").asString())).isEqualTo(SHIPPED_AT);

		assertThat(body.path("shipmentCorrections")).singleElement().satisfies(entry -> {
			assertThat(entry.path("adminId").asString()).isEqualTo(this.adminYId.toString());
			assertThat(entry.path("adminEmail").asString()).isEqualTo(ADMIN_Y_EMAIL);
			assertThat(Instant.parse(entry.path("correctedAt").asString())).isEqualTo(firstCorrectionAt);
			assertThat(entry.path("previousCarrier").asString()).isEqualTo("CHILEXPRESS");
			assertThat(entry.path("previousTrackingNumber").asString()).isEqualTo("CHX-1001");
			assertThat(entry.path("carrier").asString()).isEqualTo("STARKEN");
			assertThat(entry.path("trackingNumber").asString()).isEqualTo("STK-2002");
		});

		// US5-2: un correo con los datos corregidos
		List<MimeMessage> emails = this.mailSender.awaitMessages(1);
		assertThat(emails).hasSize(1);
		assertThat(RecordingMailSender.text(emails.getFirst())).contains("Starken").contains("STK-2002");

		// Segunda corrección: orden más antigua primero en adminGet
		Instant secondCorrectionAt = firstCorrectionAt.plus(Duration.ofMinutes(5));
		this.mutableClock.set(secondCorrectionAt);
		assertThat(this.client.adminCorrectShipment(orderId, "BLUE_EXPRESS", "BX-3003", this.adminXToken)
			.getStatus()
			.value()).isEqualTo(200);

		EntityExchangeResult<String> adminView = this.client.adminGet(orderId, this.adminXToken);
		assertThat(adminView.getStatus().value()).isEqualTo(200);
		JsonNode corrections = json(adminView).path("shipmentCorrections");
		assertThat(corrections).hasSize(2);
		assertThat(corrections.get(0).path("trackingNumber").asString()).isEqualTo("STK-2002");
		assertThat(corrections.get(1).path("previousCarrier").asString()).isEqualTo("STARKEN");
		assertThat(corrections.get(1).path("previousTrackingNumber").asString()).isEqualTo("STK-2002");
		assertThat(corrections.get(1).path("carrier").asString()).isEqualTo("BLUE_EXPRESS");
		assertThat(corrections.get(1).path("trackingNumber").asString()).isEqualTo("BX-3003");

		// Auditoría ORDER_SHIPMENT: despacho + 2 correcciones
		List<Map<String, Object>> audits = this.jdbc
			.sql("SELECT previous_value, new_value FROM admin_audit_entries WHERE resource_id = :id AND change_type = 'ORDER_SHIPMENT' ORDER BY occurred_at, id")
			.param("id", orderId)
			.query()
			.listOfRows();
		assertThat(audits).hasSize(3);
		assertThat(audits.get(1).get("previous_value")).isEqualTo("CHILEXPRESS CHX-1001");
		assertThat(audits.get(1).get("new_value")).isEqualTo("STARKEN STK-2002");
		assertThat(audits.get(2).get("previous_value")).isEqualTo("STARKEN STK-2002");
		assertThat(audits.get(2).get("new_value")).isEqualTo("BLUE_EXPRESS BX-3003");

		// El cliente ve los datos vigentes pero nunca shipmentCorrections
		EntityExchangeResult<String> customerView = this.client.get(orderId, this.customerToken);
		assertThat(customerView.getStatus().value()).isEqualTo(200);
		assertThat(json(customerView).path("shipment").path("trackingNumber").asString()).isEqualTo("BX-3003");
		assertThat(customerView.getResponseBody()).doesNotContain("shipmentCorrections");
	}

	@Test
	@DisplayName("US5-3: mismos valores (con espacios) → 200 idempotente sin corrección, auditoría ni correo")
	void shouldBeNoOpWhenCarrierAndTrackingMatchCurrentValues() {
		UUID orderId = shippedOrder("CORREOS_CHILE", "CC-7788");
		this.mailSender.awaitMessages(1);
		this.mailSender.clear();
		long auditsBefore = shipmentAuditCount(orderId);

		EntityExchangeResult<String> result = this.client.adminCorrectShipment(orderId, "CORREOS_CHILE", "  CC-7788 ",
				this.adminYToken);

		assertThat(result.getStatus().value()).isEqualTo(200);
		assertThat(json(result).path("shipmentCorrections")).isEmpty();
		assertThat(shipmentAuditCount(orderId)).isEqualTo(auditsBefore);
		Awaitility.await()
			.during(Duration.ofMillis(300))
			.atMost(Duration.ofSeconds(2))
			.until(() -> this.mailSender.messages().isEmpty());
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(value = OrderStatus.class, names = { "PENDING_PAYMENT", "PAID", "DELIVERED", "CANCELLED" })
	@DisplayName("US5-4: fuera de SHIPPED → 409 order-status-conflict sin corrección, auditoría ni correo")
	void shouldRejectCorrectionWhenOrderIsNotShipped(OrderStatus status) {
		UUID product = UUID.randomUUID();
		UUID orderId = this.orders.order(this.customerId, "cliente@example.com", status, CREATED, CREATED,
				Map.of(product, 1), Map.of(product, 10_000L), Map.of(), 3_990L);

		EntityExchangeResult<String> result = this.client.adminCorrectShipment(orderId, "CHILEXPRESS", "CHX-9999",
				this.adminXToken);

		assertThat(result.getStatus().value()).isEqualTo(409);
		assertThat(json(result).path("type").asString()).isEqualTo("urn:mangateca:problem:order-status-conflict");
		assertThat(shipmentAuditCount(orderId)).isZero();
		Awaitility.await()
			.during(Duration.ofMillis(300))
			.atMost(Duration.ofSeconds(2))
			.until(() -> this.mailSender.messages().isEmpty());
	}

	@ParameterizedTest(name = "{0}")
	@CsvSource({
			"sin carrier, '{\"trackingNumber\":\"CHX-1234\"}', carrier",
			"carrier inválido, '{\"carrier\":\"DHL\",\"trackingNumber\":\"CHX-1234\"}', carrier",
			"guía muy corta, '{\"carrier\":\"CHILEXPRESS\",\"trackingNumber\":\"ab\"}', trackingNumber",
			"guía en blanco, '{\"carrier\":\"CHILEXPRESS\",\"trackingNumber\":\"   \"}', trackingNumber"
	})
	@DisplayName("Validación de cuerpo inválido → 400 (incluso sobre orden inexistente) y válida inexistente → 404")
	void shouldValidateBodyBeforeNotFound(String label, String body, String expectedField) {
		UUID missingId = UUID.randomUUID();

		EntityExchangeResult<String> bad = this.client.adminUpdateShipment(missingId, body, this.adminXToken);
		assertThat(bad.getStatus().value()).isEqualTo(400);
		assertThat(json(bad).path("errors")).anySatisfy(err -> assertThat(err.path("field").asString())
			.isEqualTo(expectedField));

		EntityExchangeResult<String> notFound = this.client.adminCorrectShipment(missingId, "CHILEXPRESS", "CHX-1234",
				this.adminXToken);
		assertThat(notFound.getStatus().value()).isEqualTo(404);
	}

	@Test
	@DisplayName("Orden SHIPPED sin despacho previo → 200 con anteriores nulos y shippedAt del historial SHIPPED")
	void shouldCorrectLegacyShippedOrderWithoutPreviousShipment() {
		UUID product = UUID.randomUUID();
		Instant legacyShippedAt = Instant.parse("2026-11-10T15:30:00Z");
		UUID orderId = this.orders.order(this.customerId, "cliente@example.com", OrderStatus.SHIPPED, CREATED,
				legacyShippedAt.minus(Duration.ofDays(1)), Map.of(product, 1), Map.of(product, 10_000L), Map.of(), 0L);

		EntityExchangeResult<String> result = this.client.adminCorrectShipment(orderId, "BLUE_EXPRESS", "BX-LEGACY",
				this.adminXToken);

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode body = json(result);
		assertThat(body.path("shipment").path("carrier").asString()).isEqualTo("BLUE_EXPRESS");
		assertThat(body.path("shipment").path("trackingNumber").asString()).isEqualTo("BX-LEGACY");
		assertThat(Instant.parse(body.path("shipment").path("shippedAt").asString())).isEqualTo(legacyShippedAt);
		assertThat(body.path("shipmentCorrections")).singleElement().satisfies(entry -> {
			assertThat(entry.has("previousCarrier")).isTrue();
			assertThat(entry.path("previousCarrier").isNull()).isTrue();
			assertThat(entry.has("previousTrackingNumber")).isTrue();
			assertThat(entry.path("previousTrackingNumber").isNull()).isTrue();
			assertThat(entry.path("carrier").asString()).isEqualTo("BLUE_EXPRESS");
			assertThat(entry.path("trackingNumber").asString()).isEqualTo("BX-LEGACY");
		});
		List<Map<String, Object>> audits = this.jdbc
			.sql("SELECT previous_value, new_value FROM admin_audit_entries WHERE resource_id = :id AND change_type = 'ORDER_SHIPMENT'")
			.param("id", orderId)
			.query()
			.listOfRows();
		assertThat(audits).singleElement().satisfies(row -> {
			assertThat(row.get("previous_value")).isNull();
			assertThat(row.get("new_value")).isEqualTo("BLUE_EXPRESS BX-LEGACY");
		});
	}

	private UUID shippedOrder(String carrier, String trackingNumber) {
		UUID product = UUID.randomUUID();
		UUID orderId = this.orders.order(this.customerId, "cliente@example.com", OrderStatus.PAID, CREATED, CREATED,
				Map.of(product, 1), Map.of(product, 10_000L), Map.of(), 3_990L);
		this.mutableClock.set(SHIPPED_AT);
		assertThat(this.client.adminShip(orderId, carrier, trackingNumber, this.adminXToken).getStatus().value())
			.isEqualTo(200);
		return orderId;
	}

	private long shipmentAuditCount(UUID orderId) {
		return this.jdbc
			.sql("SELECT count(*) FROM admin_audit_entries WHERE resource_id = :id AND change_type = 'ORDER_SHIPMENT'")
			.param("id", orderId)
			.query(Long.class)
			.single();
	}

}
