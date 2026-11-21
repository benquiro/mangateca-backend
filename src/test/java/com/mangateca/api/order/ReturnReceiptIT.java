package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.application.payment.PaymentGateway;
import com.mangateca.api.order.application.payment.PaymentGatewayUnavailableException;
import com.mangateca.api.order.application.payment.RefundRequest;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.order.support.ReturnTestSupport;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import jakarta.mail.internet.MimeMessage;
import com.mangateca.api.mail.support.RecordingMailSender;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;

/**
 * 034 US11, escenarios 5 a 7 (FR-026, FR-026a, FR-026b): decisión del administrador, recepción con reembolso y
 * reposición {@code RETURN}, fallo y reintento de la pasarela, y recepción repetida o concurrente con un solo reembolso.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class ReturnReceiptIT {

	private static final Instant DELIVERED_AT = Instant.parse("2026-11-01T12:00:00Z");

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MutableClock clock;

	@MockitoSpyBean
	private PaymentGateway gateway;

	@Autowired
	private RecordingMailSender mailSender;

	private OrderClient client;

	private ReturnTestSupport returns;

	private OrderTestData orders;

	private InventoryTestData inventory;

	private CatalogTestData catalog;

	private UUID customer;

	private String customerToken;

	private String adminToken;

	private UUID productA;

	private UUID productB;

	@BeforeEach
	void setUp() {
		this.mailSender.clear();
		this.mailSender.failAlways(false);
		reset(this.gateway);
		this.client = new OrderClient(this.restClient);
		this.returns = new ReturnTestSupport(this.client, this.jdbc);
		this.orders = new OrderTestData(this.jdbc);
		CartTestData carts = new CartTestData(this.jdbc);
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		this.orders.clear();
		carts.clear();
		this.catalog.clear();
		this.clock.set(DELIVERED_AT.plus(Duration.ofDays(1)));
		this.customer = UUID.randomUUID();
		this.customerToken = this.tokens.token(this.customer.toString(), List.of("CUSTOMER"), "ana@example.com");
		this.adminToken = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"), "x-admin@example.com");
		this.productA = CartTestData.publishedProduct(this.catalog, this.inventory, "A " + UUID.randomUUID(), 1050, 5);
		this.productB = CartTestData.publishedProduct(this.catalog, this.inventory, "B " + UUID.randomUUID(), 300, 5);
	}

	private UUID deliveredOrder() {
		Map<UUID, Integer> quantities = new LinkedHashMap<>();
		quantities.put(this.productA, 2);
		quantities.put(this.productB, 3);
		Map<UUID, Long> prices = Map.of(this.productA, 1050L, this.productB, 300L);
		Instant paidAt = DELIVERED_AT.minus(Duration.ofDays(2));
		return this.orders.order(this.customer, "ana@example.com", OrderStatus.DELIVERED,
				paidAt.minus(Duration.ofHours(1)), paidAt, quantities, prices, Map.of(this.productA, "Uno"));
	}

	/** Solicitud creada por la API para 1 unidad de A y 2 de B (importe 1650). */
	private UUID createdRequest(UUID orderId) {
		List<UUID> lines = this.returns.lineIds(orderId);
		Map<UUID, Integer> quantities = new LinkedHashMap<>();
		quantities.put(lines.get(0), 1);
		quantities.put(lines.get(1), 2);
		EntityExchangeResult<String> created = this.returns.create(orderId,
				ReturnTestSupport.createBody("WRONG_ITEM", null, quantities), this.customerToken);
		assertThat(created.getStatus().value()).isEqualTo(201);
		return UUID.fromString(json(created).path("id").asString());
	}

	private UUID acceptedRequest(UUID orderId) {
		UUID requestId = createdRequest(orderId);
		assertThat(this.returns.decide(requestId, "ACCEPTED", null, this.adminToken).getStatus().value()).isEqualTo(200);
		return requestId;
	}

	private int stock(UUID productId) {
		return ((Number) this.inventory.findStock(productId).orElseThrow().get("quantity")).intValue();
	}

	private static String expectedKey(UUID requestId) {
		return UUID.nameUUIDFromBytes(("return-refund:" + requestId).getBytes(StandardCharsets.UTF_8)).toString();
	}

	@Test
	@DisplayName("escenario 5: aceptar una solicitud pendiente la deja esperando la recepción, sin reembolso ni stock")
	void shouldAcceptAndWaitForReceipt() {
		UUID orderId = deliveredOrder();
		UUID requestId = createdRequest(orderId);

		EntityExchangeResult<String> accepted = this.returns.decide(requestId, "ACCEPTED", "Envíalo a la bodega",
				this.adminToken);

		assertThat(accepted.getStatus().value()).isEqualTo(200);
		assertThat(json(accepted).path("status").asString()).isEqualTo("ACCEPTED");
		assertThat(json(accepted).path("adminComment").asString()).isEqualTo("Envíalo a la bodega");
		assertThat(json(accepted).path("decidedAt").isNull()).isFalse();
		assertThat(json(accepted).path("decidedBy").asString()).isEqualTo("x-admin@example.com");
		assertThat(json(accepted).path("deliveredAt").asString()).isEqualTo(DELIVERED_AT.toString());
		assertThat(json(accepted).path("customer").path("id").asString()).isEqualTo(this.customer.toString());
		assertThat(json(accepted).path("customer").path("email").asString()).isEqualTo("ana@example.com");
		assertThat(json(accepted).path("customer").path("name").asString()).isNotBlank();
		assertThat(json(accepted).path("refundedAt").isNull()).isTrue();
		verify(this.gateway, times(0)).refund(any());
		assertThat(this.returns.returnMovements(this.productA)).isEmpty();
		assertThat(stock(this.productA)).isEqualTo(5);
		Map<String, Object> audit = this.jdbc
			.sql("SELECT change_type, resource_type, previous_value, new_value, note, actor_email FROM admin_audit_entries WHERE resource_id = :orderId AND change_type = 'RETURN_STATUS'")
			.param("orderId", orderId)
			.query()
			.singleRow();
		assertThat(audit.get("resource_type")).isEqualTo("ORDER");
		assertThat(audit.get("previous_value")).isEqualTo("PENDING");
		assertThat(audit.get("new_value")).isEqualTo("ACCEPTED");
		assertThat(audit.get("note")).isEqualTo("Envíalo a la bodega");
		assertThat(audit.get("actor_email")).isEqualTo("x-admin@example.com");

		JsonNode customerReturn = json(this.client.get(orderId, this.customerToken)).path("returnRequests").get(0);
		assertThat(customerReturn.path("status").asString()).isEqualTo("ACCEPTED");
		assertThat(customerReturn.path("deliveredAt").asString()).isEqualTo(DELIVERED_AT.toString());
		assertThat(customerReturn.path("decidedBy").isNull()).isTrue();
		assertThat(customerReturn.path("customer").isNull()).isTrue();
	}

	@Test
	@DisplayName("S17: aceptar, rechazar y reembolsar envían un correo al cliente tras confirmar; una decisión inválida no envía nada")
	void shouldEmailTheCustomerOnAcceptRejectAndRefund() throws Exception {
		UUID orderId = deliveredOrder();
		UUID requestId = createdRequest(orderId);

		assertThat(this.returns.decide(requestId, "REJECTED", null, this.adminToken).getStatus().value()).isEqualTo(400);
		assertThat(this.mailSender.messages()).as("una decisión inválida no envía correo").isEmpty();

		assertThat(this.returns.decide(requestId, "ACCEPTED", "Envíalo a la bodega", this.adminToken).getStatus().value())
			.isEqualTo(200);
		MimeMessage accepted = this.mailSender.awaitMessages(1).getFirst();
		assertThat(accepted.getAllRecipients()[0].toString()).isEqualTo("ana@example.com");
		assertThat(accepted.getSubject()).isEqualTo("Aceptamos tu solicitud de devolución");
		assertThat(RecordingMailSender.text(accepted)).contains(orderId.toString());

		assertThat(this.returns.receipt(requestId, this.adminToken).getStatus().value()).isEqualTo(200);
		MimeMessage refunded = this.mailSender.awaitMessages(2).get(1);
		assertThat(refunded.getSubject()).isEqualTo("Reembolsamos tu devolución");
		assertThat(RecordingMailSender.text(refunded)).contains(orderId.toString()).contains("$1.650");

		// repetir la recepción no reembolsa de nuevo ni reenvía el correo
		assertThat(this.returns.receipt(requestId, this.adminToken).getStatus().value()).isEqualTo(200);
		Thread.sleep(300);
		assertThat(this.mailSender.messages()).hasSize(2);
	}

	@Test
	@DisplayName("S17: el rechazo incluye el motivo escapado en el HTML; un fallo de entrega del correo no cambia la respuesta")
	void shouldEmailTheRejectionReasonAndSurviveMailFailure() throws Exception {
		UUID orderId = deliveredOrder();
		UUID requestId = createdRequest(orderId);
		this.mailSender.failAlways(true);

		EntityExchangeResult<String> rejected = this.returns.decide(requestId, "REJECTED", "Producto <b>usado</b>",
				this.adminToken);

		assertThat(rejected.getStatus().value()).isEqualTo(200);
		assertThat(json(rejected).path("status").asString()).isEqualTo("REJECTED");
		assertThat(this.returns.row(requestId).get("status")).isEqualTo("REJECTED");

		this.mailSender.failAlways(false);
		UUID secondOrder = deliveredOrder();
		UUID secondRequest = createdRequest(secondOrder);
		assertThat(this.returns.decide(secondRequest, "REJECTED", "Producto <b>usado</b>", this.adminToken).getStatus()
			.value()).isEqualTo(200);
		MimeMessage mail = this.mailSender.awaitMessages(1).getFirst();
		assertThat(mail.getSubject()).isEqualTo("No pudimos aceptar tu solicitud de devolución");
		assertThat(RecordingMailSender.text(mail)).contains("Motivo: Producto <b>usado</b>");
		assertThat(RecordingMailSender.html(mail)).contains("Producto &lt;b&gt;usado&lt;/b&gt;")
			.doesNotContain("<b>usado</b>");
	}

	@Test
	@DisplayName("escenario 5: rechazar exige comentario (400); decidir de nuevo ⇒ 409 return-request-state; estado distinto o inexistente ⇒ 400 y 404")
	void shouldValidateDecision() {
		UUID orderId = deliveredOrder();
		UUID requestId = createdRequest(orderId);

		assertThat(this.returns.decide(requestId, "REJECTED", null, this.adminToken).getStatus().value()).isEqualTo(400);
		assertThat(this.returns.decide(requestId, "REJECTED", "  ", this.adminToken).getStatus().value()).isEqualTo(400);
		assertThat(this.returns.decide(requestId, "REFUNDED", null, this.adminToken).getStatus().value()).isEqualTo(400);
		assertThat(this.returns.status(requestId)).isEqualTo("PENDING");
		assertThat(this.returns.decide(UUID.randomUUID(), "ACCEPTED", null, this.adminToken).getStatus().value())
			.isEqualTo(404);

		assertThat(this.returns.decide(requestId, "ACCEPTED", null, this.adminToken).getStatus().value()).isEqualTo(200);
		EntityExchangeResult<String> again = this.returns.decide(requestId, "REJECTED", "Tarde", this.adminToken);

		assertThat(again.getStatus().value()).isEqualTo(409);
		assertThat(json(again).path("type").asString()).isEqualTo("urn:mangateca:problem:return-request-state");
		assertThat(this.returns.status(requestId)).isEqualTo("ACCEPTED");
	}

	@Test
	@DisplayName("escenario 5: la recepción de una solicitud PENDING o REJECTED ⇒ 409 return-request-state, sin reembolso")
	void shouldRejectReceiptBeforeAcceptance() {
		UUID orderId = deliveredOrder();
		UUID pending = createdRequest(orderId);
		UUID rejected = this.returns.insert(orderId, this.customer, "REJECTED", 300, Map.of(this.returns.lineIds(orderId).get(1), 1),
				DELIVERED_AT);

		for (UUID id : List.of(pending, rejected)) {
			EntityExchangeResult<String> result = this.returns.receipt(id, this.adminToken);
			assertThat(result.getStatus().value()).isEqualTo(409);
			assertThat(json(result).path("type").asString()).isEqualTo("urn:mangateca:problem:return-request-state");
		}
		assertThat(this.returns.receipt(UUID.randomUUID(), this.adminToken).getStatus().value()).isEqualTo(404);
		verify(this.gateway, times(0)).refund(any());
		assertThat(this.returns.returnMovements(this.productB)).isEmpty();
	}

	@Test
	@DisplayName("escenario 6: la recepción reembolsa el importe de las líneas con la clave estable, marca REFUNDED y repone el stock con un movimiento RETURN con el id del pedido")
	void shouldRefundAndRestockOnReceipt() {
		UUID orderId = deliveredOrder();
		this.inventory.stock(this.productA, 0, 0);
		this.catalog.metrics(this.productA, false, 0, 0, 0);
		this.catalog.metrics(this.productB, true, 0, 0, 0);
		UUID requestId = acceptedRequest(orderId);
		assertThat(this.returns.inStock(this.productA)).isFalse();

		EntityExchangeResult<String> received = this.returns.receipt(requestId, this.adminToken);

		assertThat(received.getStatus().value()).isEqualTo(200);
		JsonNode body = json(received);
		assertThat(body.path("status").asString()).isEqualTo("REFUNDED");
		assertThat(body.path("refundAmount").asLong()).isEqualTo(1050 + 2 * 300);
		assertThat(body.path("receivedAt").isNull()).isFalse();
		assertThat(body.path("refundedAt").isNull()).isFalse();
		ArgumentCaptor<RefundRequest> captor = ArgumentCaptor.forClass(RefundRequest.class);
		verify(this.gateway, times(1)).refund(captor.capture());
		assertThat(captor.getValue().orderId()).isEqualTo(orderId);
		assertThat(captor.getValue().amount().clpValue()).isEqualTo(1650);
		assertThat(captor.getValue().paymentReference()).isEqualTo("test-" + orderId);
		assertThat(captor.getValue().idempotencyKey()).isEqualTo(expectedKey(requestId));
		Map<String, Object> row = this.returns.row(requestId);
		assertThat(row.get("status")).isEqualTo("REFUNDED");
		assertThat((String) row.get("refund_gateway_reference")).startsWith("sim_");
		assertThat(stock(this.productA)).isEqualTo(1);
		assertThat(stock(this.productB)).isEqualTo(7);
		assertThat(this.returns.inStock(this.productA)).isTrue();
		List<Map<String, Object>> movements = this.returns.returnMovements(this.productB);
		assertThat(movements).hasSize(1);
		assertThat(movements.get(0).get("order_id")).isEqualTo(orderId);
		assertThat(((Number) movements.get(0).get("delta")).intValue()).isEqualTo(2);
		assertThat(movements.get(0).get("admin_id")).isNull();
		assertThat(this.returns.returnMovements(this.productA)).hasSize(1);
	}

	@Test
	@DisplayName("escenario 7: si la pasarela falla ⇒ 502 refund-failed, la solicitud queda REFUND_FAILED sin stock; el reintento ⇒ REFUNDED con un solo reembolso y una sola reposición")
	void shouldFailThenRetryWithSameKey() {
		UUID orderId = deliveredOrder();
		UUID requestId = acceptedRequest(orderId);
		doThrow(new PaymentGatewayUnavailableException()).when(this.gateway).refund(any());

		EntityExchangeResult<String> failed = this.returns.receipt(requestId, this.adminToken);

		assertThat(failed.getStatus().value()).isEqualTo(502);
		assertThat(json(failed).path("type").asString()).isEqualTo("urn:mangateca:problem:refund-failed");
		Map<String, Object> row = this.returns.row(requestId);
		assertThat(row.get("status")).isEqualTo("REFUND_FAILED");
		assertThat(((Number) row.get("refund_failure_count")).intValue()).isEqualTo(1);
		assertThat(row.get("refund_gateway_reference")).isNull();
		assertThat(stock(this.productA)).isEqualTo(5);
		assertThat(this.returns.returnMovements(this.productA)).isEmpty();
		assertThat(json(this.client.get(orderId, this.customerToken)).path("returnRequests").get(0).path("status")
			.asString()).isEqualTo("REFUND_FAILED");

		reset(this.gateway);
		EntityExchangeResult<String> retried = this.returns.receipt(requestId, this.adminToken);

		assertThat(retried.getStatus().value()).isEqualTo(200);
		assertThat(json(retried).path("status").asString()).isEqualTo("REFUNDED");
		ArgumentCaptor<RefundRequest> captor = ArgumentCaptor.forClass(RefundRequest.class);
		verify(this.gateway, times(1)).refund(captor.capture());
		assertThat(captor.getValue().idempotencyKey()).isEqualTo(expectedKey(requestId));
		assertThat(stock(this.productA)).isEqualTo(6);
		assertThat(this.returns.returnMovements(this.productA)).hasSize(1);
		assertThat(this.returns.returnMovements(this.productB)).hasSize(1);
	}

	@Test
	@DisplayName("escenario 7: un reembolso fallido sembrado se reintenta con la recepción sin doble reembolso ni doble reposición")
	void shouldRetryFailedRefundFromStoredState() {
		UUID orderId = deliveredOrder();
		UUID lineA = this.returns.lineIds(orderId).get(0);
		UUID requestId = this.returns.insert(orderId, this.customer, "REFUND_FAILED", 1050, Map.of(lineA, 1),
				DELIVERED_AT);

		EntityExchangeResult<String> retried = this.returns.receipt(requestId, this.adminToken);

		assertThat(retried.getStatus().value()).isEqualTo(200);
		assertThat(json(retried).path("status").asString()).isEqualTo("REFUNDED");
		assertThat(this.returns.returnMovements(this.productA)).hasSize(1);
		assertThat(stock(this.productA)).isEqualTo(6);
		verify(this.gateway, times(1)).refund(any());
	}

	@Test
	@DisplayName("la recepción repetida responde 200 REFUNDED sin volver a llamar a la pasarela ni reponer stock")
	void shouldIgnoreRepeatedReceipt() {
		UUID orderId = deliveredOrder();
		UUID requestId = acceptedRequest(orderId);
		assertThat(this.returns.receipt(requestId, this.adminToken).getStatus().value()).isEqualTo(200);
		Map<String, Object> first = this.returns.row(requestId);

		EntityExchangeResult<String> repeated = this.returns.receipt(requestId, this.adminToken);

		assertThat(repeated.getStatus().value()).isEqualTo(200);
		assertThat(json(repeated).path("status").asString()).isEqualTo("REFUNDED");
		verify(this.gateway, times(1)).refund(any());
		assertThat(this.returns.returnMovements(this.productA)).hasSize(1);
		assertThat(this.returns.returnMovements(this.productB)).hasSize(1);
		assertThat(stock(this.productA)).isEqualTo(6);
		assertThat(this.returns.row(requestId).get("refund_gateway_reference"))
			.isEqualTo(first.get("refund_gateway_reference"));
	}

	@Test
	@DisplayName("dos recepciones concurrentes comparten la clave del reembolso: la pasarela reembolsa una vez y el stock se repone una sola vez")
	void shouldRefundOnceUnderConcurrentReceipts() throws Exception {
		UUID orderId = deliveredOrder();
		UUID requestId = acceptedRequest(orderId);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Callable<Integer> receipt = () -> this.returns.receipt(requestId, this.adminToken).getStatus().value();
			Future<Integer> first = executor.submit(receipt);
			Future<Integer> second = executor.submit(receipt);

			assertThat(first.get()).isEqualTo(200);
			assertThat(second.get()).isEqualTo(200);
		}
		finally {
			executor.shutdownNow();
		}

		assertThat(this.returns.status(requestId)).isEqualTo("REFUNDED");
		assertThat(this.returns.returnMovements(this.productA)).hasSize(1);
		assertThat(this.returns.returnMovements(this.productB)).hasSize(1);
		assertThat(stock(this.productA)).isEqualTo(6);
		assertThat(stock(this.productB)).isEqualTo(7);
		ArgumentCaptor<RefundRequest> captor = ArgumentCaptor.forClass(RefundRequest.class);
		verify(this.gateway, org.mockito.Mockito.atLeastOnce()).refund(captor.capture());
		assertThat(captor.getAllValues()).extracting(RefundRequest::idempotencyKey).containsOnly(expectedKey(requestId));
		long references = this.jdbc.sql("SELECT count(DISTINCT refund_gateway_reference) FROM return_requests WHERE id = :id")
			.param("id", requestId)
			.query(Long.class)
			.single();
		assertThat(references).isEqualTo(1);
	}

	@Test
	@DisplayName("el listado de administración se filtra por estado, de la más reciente a la más antigua, y el detalle incluye las líneas")
	void shouldListAndGetForAdmin() {
		UUID orderId = deliveredOrder();
		UUID lineB = this.returns.lineIds(orderId).get(1);
		UUID older = this.returns.insert(orderId, this.customer, "PENDING", 300, Map.of(lineB, 1), DELIVERED_AT);
		UUID newer = this.returns.insert(orderId, this.customer, "ACCEPTED", 300, Map.of(lineB, 1),
				DELIVERED_AT.plusSeconds(60));

		JsonNode all = json(this.returns.adminList("", this.adminToken));
		JsonNode accepted = json(this.returns.adminList("status=ACCEPTED", this.adminToken));
		JsonNode detail = json(this.returns.adminGet(older, this.adminToken));

		assertThat(all.path("content")).hasSize(2);
		assertThat(all.path("content").get(0).path("id").asString()).isEqualTo(newer.toString());
		assertThat(all.path("content").get(1).path("id").asString()).isEqualTo(older.toString());
		assertThat(all.path("content").get(0).path("lines").get(0).path("title").asString()).isEqualTo("Producto 2");
		assertThat(all.path("page").path("totalElements").asLong()).isEqualTo(2);
		assertThat(accepted.path("content")).hasSize(1);
		assertThat(accepted.path("content").get(0).path("status").asString()).isEqualTo("ACCEPTED");
		assertThat(detail.path("status").asString()).isEqualTo("PENDING");
		assertThat(detail.path("lines")).hasSize(1);
		assertThat(this.returns.adminGet(UUID.randomUUID(), this.adminToken).getStatus().value()).isEqualTo(404);
		assertThat(this.returns.adminList("status=BOGUS", this.adminToken).getStatus().value()).isEqualTo(400);
	}

	@Test
	@DisplayName("sin devoluciones previas, los reembolsos de la cancelación (feature 008) siguen intactos: la pasarela se usa con su propia clave")
	void shouldNotTouchCancellationRefundKey() {
		UUID orderId = deliveredOrder();
		UUID requestId = acceptedRequest(orderId);
		doReturn("sim_fixed").when(this.gateway).refund(any());

		this.returns.receipt(requestId, this.adminToken);

		ArgumentCaptor<RefundRequest> captor = ArgumentCaptor.forClass(RefundRequest.class);
		verify(this.gateway).refund(captor.capture());
		assertThat(captor.getValue().idempotencyKey()).isNotEqualTo(
				UUID.nameUUIDFromBytes(("refund:" + requestId).getBytes(StandardCharsets.UTF_8)).toString());
		assertThat(this.returns.row(requestId).get("refund_gateway_reference")).isEqualTo("sim_fixed");
	}

}
