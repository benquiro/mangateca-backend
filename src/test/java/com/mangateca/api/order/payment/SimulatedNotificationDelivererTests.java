package com.mangateca.api.order.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.mangateca.api.order.config.PaymentProperties;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.web.WebhookSignatureVerifier;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ScheduledFuture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.Trigger;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** Unitarios de {@link SimulatedNotificationDeliverer} sin esperas reales (T032). */
@ExtendWith(OutputCaptureExtension.class)
class SimulatedNotificationDelivererTests {

	private static final String SECRET = "test-webhook-secret-not-for-production-32b";

	private static final String WEBHOOK_URL = "http://localhost:8080/api/v1/webhooks/payments";

	@Test
	@DisplayName("Programa entrega tras delivery-delay y completa al recibir 200")
	void shouldDeliverAfterDelayAndStopOn2xx() {
		Instant start = Instant.parse("2026-11-14T10:00:00Z");
		MutableClock clock = new MutableClock();
		clock.set(start);
		ManualScheduler scheduler = new ManualScheduler();
		SimulatedNotificationQueue queue = new SimulatedNotificationQueue();
		WebhookSigner signer = new WebhookSigner(SECRET);
		PaymentProperties properties = properties(WEBHOOK_URL, Duration.ofSeconds(2), 3);
		RestClient.Builder builder = RestClient.builder();
		MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
		new SimulatedNotificationDeliverer(queue, signer, properties, scheduler, builder, new MockEnvironment(), clock);

		SimulatedNotification notification = signed(signer, "sim_ok_1", "req-1", start);
		server.expect(requestTo(WEBHOOK_URL + "?data.id=sim_ok_1&type=payment"))
			.andExpect(method(HttpMethod.POST))
			.andExpect(header("x-request-id", "req-1"))
			.andExpect(header("x-signature", notification.signature()))
			.andRespond(withSuccess());

		queue.enqueue(notification);

		assertThat(scheduler.scheduledTimes()).containsExactly(start.plusSeconds(2));
		clock.advance(Duration.ofSeconds(2));
		scheduler.runNext();

		assertThat(scheduler.hasPending()).isFalse();
		server.verify();
	}

	@Test
	@DisplayName("H09: SimulatedNotificationDeliverer aplica readTimeout al RestClient para no colgar hilos ante endpoint lento")
	void shouldFailFastWhenWebhookEndpointExceedsReadTimeout(CapturedOutput output) throws Exception {
		Instant start = Instant.parse("2026-11-14T10:00:00Z");
		MutableClock clock = new MutableClock();
		clock.set(start);
		ManualScheduler scheduler = new ManualScheduler();
		SimulatedNotificationQueue queue = new SimulatedNotificationQueue();
		WebhookSigner signer = new WebhookSigner(SECRET);
		try (java.net.ServerSocket serverSocket = new java.net.ServerSocket(0)) {
			String slowUrl = "http://localhost:" + serverSocket.getLocalPort() + "/api/v1/webhooks/payments";
			PaymentProperties properties = new PaymentProperties(SECRET,
					new PaymentProperties.Simulator(true, Duration.ZERO, slowUrl, 0),
					new PaymentProperties.Idempotency(Duration.ofDays(1), Duration.ofSeconds(30), false, "0 30 3 * * *"),
					new PaymentProperties.Timeouts(Duration.ofMillis(200), Duration.ofMillis(120)));
			var provider = new org.springframework.beans.factory.support.DefaultListableBeanFactory()
				.getBeanProvider(RestClient.Builder.class);
			SimulatedNotificationDeliverer deliverer = new SimulatedNotificationDeliverer(queue, signer, properties,
					scheduler, provider, new MockEnvironment(), clock,
					new org.springframework.beans.factory.support.DefaultListableBeanFactory()
						.getBeanProvider(SimulatedNotificationDeliverer.class));
			deliverer.afterSingletonsInstantiated();

			Thread acceptor = Thread.ofVirtual().start(() -> {
				try (java.net.Socket accepted = serverSocket.accept()) {
					if (accepted.isConnected()) {
						Thread.sleep(1500);
					}
				}
				catch (Exception ignored) {
				}
			});

			queue.enqueue(signed(signer, "sim_timeout_1", "req-timeout", start));
			long startedAt = System.nanoTime();
			scheduler.runNext();
			long elapsedMs = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);
			acceptor.join(2000);

			assertThat(elapsedMs).isLessThan(1000L);
			assertThat(output.getAll()).contains("sim_timeout_1");
		}
	}

	@Test
	@DisplayName("Ante 5xx o error de red reenvía hasta 3 veces con esperas 2 s, 4 s, 8 s, mismo x-request-id y ts nuevo; luego registra WARN")
	void shouldRetryWithExponentialBackoffFreshTimestampAndWarnWhenExhausted(CapturedOutput output) {
		Instant start = Instant.parse("2026-11-14T10:00:00Z");
		MutableClock clock = new MutableClock();
		clock.set(start);
		ManualScheduler scheduler = new ManualScheduler();
		SimulatedNotificationQueue queue = new SimulatedNotificationQueue();
		WebhookSigner signer = new WebhookSigner(SECRET);
		WebhookSignatureVerifier verifier = new WebhookSignatureVerifier(properties(WEBHOOK_URL, Duration.ofSeconds(2), 3),
				clock);
		PaymentProperties properties = properties(null, Duration.ofSeconds(2), 3);
		MockEnvironment env = new MockEnvironment().withProperty("local.server.port", "9090");
		RestClient.Builder builder = RestClient.builder();
		MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
		new SimulatedNotificationDeliverer(queue, signer, properties, scheduler, builder, env, clock);

		SimulatedNotification notification = signed(signer, "sim_retry_1", "req-retry-99", start);
		String expectedUrl = "http://localhost:9090/api/v1/webhooks/payments?data.id=sim_retry_1&type=payment";

		Instant t0 = start.plusSeconds(2);
		Instant t1 = t0.plusSeconds(2);
		Instant t2 = t1.plusSeconds(4);
		Instant t3 = t2.plusSeconds(8);

		server.expect(requestTo(expectedUrl))
			.andExpect(header("x-request-id", "req-retry-99"))
			.andExpect(header("x-signature", notification.signature()))
			.andRespond(withServerError());
		server.expect(requestTo(expectedUrl))
			.andExpect(header("x-request-id", "req-retry-99"))
			.andExpect(header("x-signature", containsString("ts=" + t1.toEpochMilli() + ",")))
			.andExpect(request -> assertValidSignature(verifier, "sim_retry_1", "req-retry-99",
					request.getHeaders().getFirst("x-signature")))
			.andRespond(withException(new IOException("connection reset")));
		server.expect(requestTo(expectedUrl))
			.andExpect(header("x-request-id", "req-retry-99"))
			.andExpect(header("x-signature", containsString("ts=" + t2.toEpochMilli() + ",")))
			.andRespond(withServerError());
		server.expect(requestTo(expectedUrl))
			.andExpect(header("x-request-id", "req-retry-99"))
			.andExpect(header("x-signature", containsString("ts=" + t3.toEpochMilli() + ",")))
			.andRespond(withServerError());

		queue.enqueue(notification);

		// Intento inicial a +2s
		assertThat(scheduler.scheduledTimes()).containsExactly(t0);
		clock.set(t0);
		scheduler.runNext();

		// Reintento 1 a +2s
		assertThat(scheduler.scheduledTimes()).containsExactly(t0, t1);
		clock.set(t1);
		scheduler.runNext();

		// Reintento 2 a +4s
		assertThat(scheduler.scheduledTimes()).containsExactly(t0, t1, t2);
		clock.set(t2);
		scheduler.runNext();

		// Reintento 3 a +8s
		assertThat(scheduler.scheduledTimes()).containsExactly(t0, t1, t2, t3);
		clock.set(t3);
		scheduler.runNext();

		assertThat(scheduler.hasPending()).isFalse();
		server.verify();
		assertThat(output.getOut()).contains("WARN")
			.contains("sim_retry_1")
			.contains("req-retry-99")
			.doesNotContain("v1=")
			.doesNotContain(SECRET);
	}

	private static void assertValidSignature(WebhookSignatureVerifier verifier, String paymentId, String requestId,
			String signature) {
		assertThat(verifier.verify(signature, requestId, paymentId)).isTrue();
	}

	private static SimulatedNotification signed(WebhookSigner signer, String paymentId, String requestId, Instant ts) {
		long epochMilli = ts.toEpochMilli();
		String signature = signer.sign(paymentId, requestId, epochMilli);
		String body = "{\"action\":\"payment.updated\",\"type\":\"payment\",\"data\":{\"id\":\"" + paymentId + "\"}}";
		return new SimulatedNotification(paymentId, requestId, epochMilli, signature, body);
	}

	private static PaymentProperties properties(String webhookUrl, Duration delay, int maxRedeliveries) {
		return new PaymentProperties(SECRET, new PaymentProperties.Simulator(true, delay, webhookUrl, maxRedeliveries),
				new PaymentProperties.Idempotency(Duration.ofDays(1), Duration.ofSeconds(30), false, "0 30 3 * * *"));
	}

	private static final class ManualScheduler implements TaskScheduler {

		private final Queue<Runnable> tasks = new ArrayDeque<>();

		private final List<Instant> times = new ArrayList<>();

		@Override
		public ScheduledFuture<?> schedule(Runnable task, Trigger trigger) {
			throw new UnsupportedOperationException();
		}

		@Override
		public ScheduledFuture<?> schedule(Runnable task, Instant startTime) {
			this.tasks.add(task);
			this.times.add(startTime);
			return null;
		}

		@Override
		public ScheduledFuture<?> scheduleAtFixedRate(Runnable task, Instant startTime, Duration period) {
			throw new UnsupportedOperationException();
		}

		@Override
		public ScheduledFuture<?> scheduleAtFixedRate(Runnable task, Duration period) {
			throw new UnsupportedOperationException();
		}

		@Override
		public ScheduledFuture<?> scheduleWithFixedDelay(Runnable task, Instant startTime, Duration delay) {
			throw new UnsupportedOperationException();
		}

		@Override
		public ScheduledFuture<?> scheduleWithFixedDelay(Runnable task, Duration delay) {
			throw new UnsupportedOperationException();
		}

		void runNext() {
			Runnable next = this.tasks.poll();
			assertThat(next).isNotNull();
			next.run();
		}

		boolean hasPending() {
			return !this.tasks.isEmpty();
		}

		List<Instant> scheduledTimes() {
			return List.copyOf(this.times);
		}

	}

}
