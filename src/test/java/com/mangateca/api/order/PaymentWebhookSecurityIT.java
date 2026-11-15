package com.mangateca.api.order;

import static com.mangateca.api.order.support.OrderClient.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.application.payment.PaymentGateway;
import com.mangateca.api.order.config.PaymentProperties;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.payment.SimulatedNotificationQueue;
import com.mangateca.api.order.payment.WebhookSigner;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.order.support.PaymentNotificationClient;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

/**
 * US3: autenticidad por HMAC-SHA256, rechazo de notificaciones falsificadas/antiguas antes de leer el cuerpo,
 * consulta autoritativa y no filtración de secretos/tokens en logs (FR-021…FR-023, FR-038, FR-039, SC-002).
 */
@ExtendWith(OutputCaptureExtension.class)
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class PaymentWebhookSecurityIT {

	private static final String EMAIL = "cliente@example.com";

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MutableClock clock;

	@Autowired
	private SimulatedNotificationQueue notificationQueue;

	@Autowired
	private WebhookSigner signer;

	@Autowired
	private PaymentProperties paymentProperties;

	@Autowired
	private MeterRegistry meterRegistry;

	@MockitoSpyBean
	private PaymentGateway gateway;

	private OrderClient orders;

	private PaymentNotificationClient webhooks;

	private OrderTestData orderData;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private UUID customerId;

	private String token;

	@BeforeEach
	void setUp() {
		this.clock.set(Instant.now());
		this.notificationQueue.drain();
		this.orders = new OrderClient(this.restClient);
		this.webhooks = new PaymentNotificationClient(this.restClient, this.notificationQueue, this.signer, this.clock);
		this.orderData = new OrderTestData(this.jdbc);
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		this.orderData.clear();
		new CartTestData(this.jdbc).clear();
		this.catalog.clear();
		this.customerId = UUID.randomUUID();
		this.token = this.tokens.token(this.customerId.toString(), List.of("CUSTOMER"), EMAIL);
	}

	@Test
	@DisplayName("US3-1 / US3-2 / US3-3: sin firma, firma alterada o timestamp fuera de ventana → 401 sin cambios ni filas")
	void shouldRejectMissingForgedAndExpiredSignatures() {
		UUID orderId = pendingOrder();
		EntityExchangeResult<String> pay = this.orders.pay(orderId, "tok_visa", "idem-sec-1", this.token);
		assertThat(pay.getStatus().value()).isEqualTo(202);
		String paymentId = json(pay).path("paymentAttempts").get(0).path("gatewayReference").asString();
		String body = PaymentNotificationClient.defaultBody(paymentId);
		Instant now = this.clock.instant();
		double invalidBefore = countInvalidSignature();

		// US3-1: sin x-signature
		assertUnauthorized(this.webhooks.postRaw(paymentId, "payment", null, "req-1", body));

		// Faltan x-request-id o data.id
		String sigForReq = this.signer.sign(paymentId, "req-2", now.toEpochMilli());
		assertUnauthorized(this.webhooks.postRaw(paymentId, "payment", sigForReq, null, body));
		assertUnauthorized(this.webhooks.postRaw(null, "payment", sigForReq, "req-2", body));

		// US3-2: firma con otro secreto, otro data.id u otro x-request-id
		String wrongSecretSig = new WebhookSigner("other-secret-at-least-thirty-two-bytes-long!")
			.sign(paymentId, "req-3", now.toEpochMilli());
		assertUnauthorized(this.webhooks.postRaw(paymentId, "payment", wrongSecretSig, "req-3", body));
		assertUnauthorized(this.webhooks.postRaw("sim_other", "payment", sigForReq, "req-2", body));
		assertUnauthorized(this.webhooks.postRaw(paymentId, "payment", sigForReq, "req-tampered", body));

		// US3-3: ts de hace 5 min + 1 s y ts futuro 5 min + 1 s
		assertUnauthorized(
				this.webhooks.postSigned(paymentId, "req-old", now.minus(Duration.ofSeconds(301)), body));
		assertUnauthorized(
				this.webhooks.postSigned(paymentId, "req-future", now.plus(Duration.ofSeconds(301)), body));

		assertThat(this.orderData.status(orderId)).isEqualTo("PENDING_PAYMENT");
		assertThat(this.orderData.notifications(paymentId)).isEmpty();
		assertThat(countInvalidSignature()).isEqualTo(invalidBefore + 8);
	}

	@Test
	@DisplayName("Constitución V: petición sin firma y JSON inválido responde 401 (no 400)")
	void shouldReturnUnauthorizedBeforeParsingMalformedBody() {
		EntityExchangeResult<String> result = this.webhooks.postRaw("sim_missing", "payment", null, "req-bad",
				"{malformed-json");

		assertThat(result.getStatus().value()).isEqualTo(401);
	}

	@Test
	@DisplayName("US3-4 / Constitución V / FR-039: firma válida aplica el pago sin Authentication ni fuga de secretos/tokens en logs")
	void shouldProcessValidSignedWebhookWithoutAuthenticationOrSensitiveLogs(CapturedOutput output) {
		UUID orderId = pendingOrder();
		String secretToken = "tok_secret_" + UUID.randomUUID();
		EntityExchangeResult<String> pay = this.orders.pay(orderId, secretToken, "idem-sec-ok", this.token);
		assertThat(pay.getStatus().value()).isEqualTo(202);
		String paymentId = json(pay).path("paymentAttempts").get(0).path("gatewayReference").asString();
		String requestId = "req-valid-" + UUID.randomUUID();
		String rawBody = "{\"action\":\"payment.updated\",\"type\":\"payment\",\"data\":{\"id\":\"" + paymentId
				+ "\"}}";
		String signatureHeader = this.signer.sign(paymentId, requestId, this.clock.instant().toEpochMilli());

		AtomicReference<Authentication> authInService = new AtomicReference<>();
		doAnswer(invocation -> {
			authInService.set(SecurityContextHolder.getContext().getAuthentication());
			return invocation.callRealMethod();
		}).when(this.gateway).findPayment(anyString());

		EntityExchangeResult<String> delivered = this.webhooks.postRaw(paymentId, "payment", signatureHeader, requestId,
				rawBody);

		assertThat(delivered.getStatus().value()).isEqualTo(200);
		assertThat(this.orderData.status(orderId)).isEqualTo("PAID");
		assertThat(this.orderData.notifications(paymentId)).singleElement()
			.satisfies(row -> assertThat(row.get("outcome")).isEqualTo("APPLIED"));
		Authentication auth = authInService.get();
		assertThat(auth == null || auth instanceof AnonymousAuthenticationToken).isTrue();

		// La ruta webhook es permitAll sin JWT pero no abre rutas protegidas
		assertThat(this.orders.exchange(HttpMethod.GET, OrderClient.ORDERS_URI, null, null).getStatus().value())
			.isEqualTo(401);
		assertThat(
				this.orders.exchange(HttpMethod.GET, OrderClient.ADMIN_ORDERS_URI, null, null).getStatus().value())
			.isEqualTo(401);

		String logs = output.getAll();
		assertThat(logs)
			.contains("payment notification requestId=" + requestId + " paymentId=" + paymentId + " outcome=APPLIED");
		assertThat(logs).doesNotContain(signatureHeader)
			.doesNotContain(this.paymentProperties.webhookSecret())
			.doesNotContain(secretToken)
			.doesNotContain(rawBody);
	}

	@Test
	@DisplayName("US3-5 / FR-023: cuerpo que afirma aprobación mientras la pasarela sigue PENDING → DUPLICATE sin cambiar la orden")
	void shouldTrustGatewayStateInsteadOfWebhookBody() {
		UUID orderId = pendingOrder();
		EntityExchangeResult<String> pay = this.orders.pay(orderId, "tok_pending", "idem-sec-pending", this.token);
		assertThat(pay.getStatus().value()).isEqualTo(202);
		String paymentId = json(pay).path("paymentAttempts").get(0).path("gatewayReference").asString();
		String spoofedApprovedBody = "{\"action\":\"payment.approved\",\"type\":\"payment\",\"status\":\"approved\",\"data\":{\"id\":\""
				+ paymentId + "\"}}";

		EntityExchangeResult<String> result = this.webhooks.postSigned(paymentId, "req-spoof-1", this.clock.instant(),
				spoofedApprovedBody);

		assertThat(result.getStatus().value()).isEqualTo(200);
		assertThat(this.orderData.status(orderId)).isEqualTo("PENDING_PAYMENT");
		assertThat(this.orderData.attempts(orderId)).singleElement()
			.satisfies(row -> assertThat(row.get("result")).isEqualTo("PENDING"));
		assertThat(this.orderData.notifications(paymentId)).singleElement()
			.satisfies(row -> assertThat(row.get("outcome")).isEqualTo("DUPLICATE"));
	}

	private UUID pendingOrder() {
		UUID product = CartTestData.publishedProduct(this.catalog, this.inventory, "P " + UUID.randomUUID(), 1000, 5);
		return this.orderData.order(this.customerId, EMAIL, OrderStatus.PENDING_PAYMENT, this.clock.instant(),
				Map.of(product, 1), Map.of(product, 1000L));
	}

	private double countInvalidSignature() {
		return this.meterRegistry.get("mangateca.payments.notifications")
			.tag("outcome", "invalid_signature")
			.counter()
			.count();
	}

	private static void assertUnauthorized(EntityExchangeResult<String> result) {
		assertThat(result.getStatus().value()).isEqualTo(401);
	}

}
