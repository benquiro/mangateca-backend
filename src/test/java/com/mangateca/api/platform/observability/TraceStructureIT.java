package com.mangateca.api.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.order.support.OrderClient;
import com.mangateca.api.order.support.OrderTestData;
import com.mangateca.api.platform.observability.TracingTestSupport.SpanInspector;
import com.mangateca.api.wishlist.support.WishlistTestData;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.test.context.NestedTestConfiguration;
import org.springframework.test.context.NestedTestConfiguration.EnclosingConfiguration;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

/**
 * FR-022…FR-024 / FR-029 / US3-1, US3-2, US3-5, US3-7: estructura completa de trazas HTTP, SQL, Redis,
 * pasarela de pago, oyentes asíncronos con correo, tareas programadas, traceparent entrante y atributos de recurso.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "management.tracing.sampling.probability=1.0",
				"mangateca.payments.simulator.auto-deliver=true",
				"mangateca.payments.simulator.delivery-delay=PT0.1S" })
@AutoConfigureRestTestClient
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, TracingTestSupport.class })
class TraceStructureIT {

	@Autowired
	private RestTestClient client;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private SpanInspector spans;

	@BeforeEach
	void resetSpans() {
		this.spans.reset();
	}

	@Test
	@DisplayName("US3-1/2: checkout + pago simulado y reposición de stock trazan HTTP, JDBC, Redis, pasarela, oyente y correo")
	void shouldTraceCheckoutPaymentAndAsyncListenerMail() {
		CatalogTestData catalog = new CatalogTestData(this.jdbc);
		InventoryTestData inventory = new InventoryTestData(this.jdbc);
		CartTestData carts = new CartTestData(this.jdbc);
		OrderTestData orders = new OrderTestData(this.jdbc);
		WishlistTestData wishlist = new WishlistTestData(this.jdbc);
		orders.clear();
		carts.clear();
		wishlist.clear();
		catalog.clear();

		UUID publisherId = catalog.publisher("Editorial Trace " + UUID.randomUUID());
		UUID productId = catalog.product("Manga Trace", publisherId)
			.price(2500)
			.status(PublicationStatus.PUBLISHED)
			.insert();
		inventory.stock(productId, 5, 0);

		UUID customerId = UUID.randomUUID();
		String customerToken = this.tokens.token(customerId.toString(), List.of("CUSTOMER"),
				"trace-customer@example.com");
		UUID cartId = carts.cart(customerId);
		carts.line(cartId, productId, 1, 1);

		OrderClient orderClient = new OrderClient(this.client);
		EntityExchangeResult<String> placed = orderClient.place(6490, OrderClient.validAddress(), customerToken);
		assertThat(placed.getStatus().value()).isEqualTo(201);
		UUID orderId = UUID.fromString(OrderClient.json(placed).path("id").asString());

		this.spans.reset();
		EntityExchangeResult<String> paid = orderClient.pay(orderId, "tok_visa", customerToken);
		assertThat(paid.getStatus().value()).isEqualTo(202);

		// El cliente recibe la respuesta antes de que el filtro de observación cierre el span del servidor.
		SpanData payRoot = await().atMost(Duration.ofSeconds(5))
			.until(() -> this.spans.all()
				.stream()
				.filter(span -> span.getKind() == SpanKind.SERVER
						&& "/api/v1/orders/{orderId}/payments".equals(SpanInspector.attr(span, "uri")))
				.findFirst(), Optional::isPresent)
			.orElseThrow();

		assertThat(payRoot.getName()).isEqualTo("http post /api/v1/orders/{orderId}/payments");
		assertThat(SpanInspector.attr(payRoot, "method")).isEqualTo("POST");
		assertThat(SpanInspector.attr(payRoot, "status")).isEqualTo("202");
		assertThat(SpanInspector.attr(payRoot, "outcome")).isEqualTo("SUCCESS");
		assertThat(payRoot.getResource().getAttribute(io.opentelemetry.api.common.AttributeKey.stringKey("service.name")))
			.isEqualTo("mangateca-api");
		assertThat(payRoot.getResource()
			.getAttribute(io.opentelemetry.api.common.AttributeKey.stringKey("service.instance.id"))).isNotBlank();

		List<SpanData> payTrace = this.spans.byTraceId(payRoot.getTraceId());
		assertThat(payTrace).anyMatch(span -> "query".equals(span.getName()));
		assertThat(payTrace).anyMatch(span -> "mangateca.payment.gateway".equals(span.getName())
				&& "charge".equals(SpanInspector.attr(span, "operation")));
		assertThat(payTrace).anyMatch(TraceStructureIT::isRedisCommandSpan);

		// Paso HTTP cliente de entrega de webhook simulada (FR-023, FR-026, contracts/observability.md)
		await().atMost(Duration.ofSeconds(6)).untilAsserted(() -> {
			SpanData webhookClient = this.spans.all()
				.stream()
				.filter(span -> span.getKind() == SpanKind.CLIENT
						&& "POST".equals(SpanInspector.attr(span, "method"))
						&& String.valueOf(SpanInspector.attr(span, "uri")).contains("/api/v1/webhooks/payments"))
				.findFirst()
				.orElse(null);
			assertThat(webhookClient).isNotNull();
			assertThat(SpanInspector.attr(webhookClient, "status")).isEqualTo("200");
			assertThat(SpanInspector.attr(webhookClient, "uri")).contains("data.id={paymentId}");
			assertThat(SpanInspector.attr(webhookClient, "http.url")).isNull();
			assertThat(webhookClient.getAttributes().asMap().toString()).doesNotContain("tok_visa");
		});

		// Flujo asíncrono con oyente (@ApplicationModuleListener) y envio de correo en la misma traza
		UUID soldOutId = catalog.product("Manga Reponer", publisherId)
			.price(2500)
			.status(PublicationStatus.PUBLISHED)
			.insert();
		inventory.stock(soldOutId, 0, 0);
		UUID wisher = wishlist.customer("wisher-trace@example.com");
		wishlist.item(wisher, soldOutId, Instant.now());
		UUID adminId = wishlist.admin("admin-trace@example.com");
		String adminToken = this.tokens.token(adminId.toString(), List.of("ADMIN"), "admin-trace@example.com");

		this.spans.reset();
		EntityExchangeResult<String> replenished = this.client.post()
			.uri("/api/v1/admin/products/" + soldOutId + "/stock-movements")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
			.contentType(MediaType.APPLICATION_JSON)
			.body("{\"delta\":5,\"reason\":\"RESTOCK\",\"version\":0}")
			.exchange()
			.returnResult(String.class);
		assertThat(replenished.getStatus().value()).isEqualTo(201);

		SpanData restockRoot = this.spans.all()
			.stream()
			.filter(span -> span.getKind() == SpanKind.SERVER
					&& "/api/v1/admin/products/{id}/stock-movements".equals(SpanInspector.attr(span, "uri")))
			.findFirst()
			.orElseThrow();

		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
			List<SpanData> restockTrace = this.spans.byTraceId(restockRoot.getTraceId());
			assertThat(restockTrace).anyMatch(span -> "mangateca.mail.send".equals(span.getName())
					&& "restock_alert".equals(SpanInspector.attr(span, "type"))
					&& restockRoot.getSpanId().equals(span.getParentSpanId())
					&& span.getParentSpanContext().isValid());
			assertThat(restockTrace).anyMatch(span -> !span.getSpanId().equals(restockRoot.getSpanId())
					&& restockRoot.getSpanId().equals(span.getParentSpanId())
					&& span.getKind() != SpanKind.CLIENT);
		});
	}

	@Test
	@DisplayName("FR-029: una petición con traceparent entrante continúa ese traceId")
	void shouldContinueInboundTraceparent() {
		String incomingTraceId = "4bf92f3577b34da6a3ce929d0e0e4736";
		String incomingParentId = "00f067aa0ba902b7";

		EntityExchangeResult<String> result = this.client.get()
			.uri("/api/v1/products")
			.header("traceparent", "00-" + incomingTraceId + "-" + incomingParentId + "-01")
			.exchange()
			.returnResult(String.class);

		assertThat(result.getStatus().value()).isEqualTo(200);
		List<SpanData> traceSpans = this.spans.byTraceId(incomingTraceId);
		assertThat(traceSpans).isNotEmpty();
		assertThat(traceSpans).anyMatch(span -> incomingParentId.equals(span.getParentSpanId()));
	}

	private static boolean isRedisCommandSpan(SpanData span) {
		String system = SpanInspector.attr(span, "db.system");
		if ("redis".equalsIgnoreCase(system)) {
			return true;
		}
		String systemName = SpanInspector.attr(span, "db.system.name");
		return "redis".equalsIgnoreCase(systemName) || "evalsha".equalsIgnoreCase(span.getName());
	}

	@Nested
	@NestedTestConfiguration(EnclosingConfiguration.OVERRIDE)
	@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
			properties = { "management.tracing.sampling.probability=1.0",
					"mangateca.observability.events.scheduling.enabled=true" })
	@AutoConfigureRestTestClient
	@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class, TracingTestSupport.class,
			ScheduledTraceProbe.class })
	@DisplayName("Tareas programadas")
	class ScheduledTrace {

		@Autowired
		private ScheduledTraceProbe probe;

		@Autowired
		private SpanInspector nestedSpans;

		@Test
		@DisplayName("FR-022 / US3-7: una tarea programada crea traza raíz tasks.scheduled.execution con sus consultas SQL")
		void shouldCreateRootTraceForScheduledTaskWithQueries() {
			await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
				assertThat(this.probe.runs()).isGreaterThanOrEqualTo(1);
				List<SpanData> scheduledSpans = this.nestedSpans.all()
					.stream()
					.filter(span -> "pingDatabase".equals(SpanInspector.attr(span, "code.function"))
							&& !span.getParentSpanContext().isValid())
					.toList();
				assertThat(scheduledSpans).isNotEmpty();
				SpanData root = scheduledSpans.getFirst();
				assertThat(root.getName()).isEqualTo("task scheduledTraceProbe.pingDatabase");
				assertThat(this.nestedSpans.byTraceId(root.getTraceId()))
					.anyMatch(child -> "query".equals(child.getName()));
			});
		}

	}

	@TestConfiguration(proxyBeanMethods = false)
	static class ScheduledTraceProbe {

		private final List<Integer> markers = new CopyOnWriteArrayList<>();

		@Autowired
		private JdbcClient jdbc;

		int runs() {
			return this.markers.size();
		}

		@Scheduled(fixedDelay = 250)
		void pingDatabase() {
			Integer value = this.jdbc.sql("SELECT 1").query(Integer.class).single();
			this.markers.add(value);
		}

	}

}
