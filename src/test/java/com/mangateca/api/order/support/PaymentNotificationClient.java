package com.mangateca.api.order.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.order.payment.SimulatedNotification;
import com.mangateca.api.order.payment.SimulatedNotificationQueue;
import com.mangateca.api.order.payment.WebhookSigner;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Envía y drena notificaciones firmadas contra {@code POST /api/v1/webhooks/payments} sin esperar hilos de fondo
 * (SC-006).
 */
public final class PaymentNotificationClient {

	public static final String WEBHOOKS_URI = "/api/v1/webhooks/payments";

	private final RestTestClient client;

	private final SimulatedNotificationQueue queue;

	private final WebhookSigner signer;

	private final Clock clock;

	public PaymentNotificationClient(RestTestClient client, SimulatedNotificationQueue queue, WebhookSigner signer,
			Clock clock) {
		this.client = client;
		this.queue = queue;
		this.signer = signer;
		this.clock = clock;
	}

	/** Inicia el cobro (esperando 202) y entrega inmediatamente las notificaciones encoladas por la pasarela (esperando 200). */
	public EntityExchangeResult<String> payAndConfirm(OrderClient orders, UUID orderId, String paymentToken,
			@Nullable String token) {
		EntityExchangeResult<String> accepted = orders.pay(orderId, paymentToken, token);
		assertThat(accepted.getStatus().value()).isEqualTo(202);
		for (EntityExchangeResult<String> result : deliverAll()) {
			assertThat(result.getStatus().value()).isEqualTo(200);
		}
		return accepted;
	}

	public List<EntityExchangeResult<String>> deliverAll() {
		List<SimulatedNotification> pending = this.queue.drain();
		List<EntityExchangeResult<String>> results = new ArrayList<>(pending.size());
		for (SimulatedNotification notification : pending) {
			results.add(deliver(notification));
		}
		return results;
	}

	public EntityExchangeResult<String> deliver(SimulatedNotification notification) {
		return postRaw(notification.paymentId(), "payment", notification.signature(), notification.requestId(),
				notification.body());
	}

	public EntityExchangeResult<String> postSigned(String paymentId, String requestId) {
		return postSigned(paymentId, requestId, this.clock.instant(), defaultBody(paymentId));
	}

	public EntityExchangeResult<String> postSigned(String paymentId, String requestId, Instant ts,
			@Nullable String body) {
		return postSignedWithQueryType(paymentId, requestId, "payment", ts, body);
	}

	public EntityExchangeResult<String> postSignedWithQueryType(String paymentId, String requestId,
			@Nullable String queryType, Instant ts, @Nullable String body) {
		String signature = this.signer.sign(paymentId, requestId, ts.toEpochMilli());
		return postRaw(paymentId, queryType, signature, requestId, body);
	}

	public EntityExchangeResult<String> postRaw(@Nullable String queryDataId, @Nullable String queryType,
			@Nullable String signature, @Nullable String requestId, @Nullable String body) {
		UriComponentsBuilder uri = UriComponentsBuilder.fromPath(WEBHOOKS_URI);
		if (queryDataId != null) {
			uri.queryParam("data.id", queryDataId);
		}
		if (queryType != null) {
			uri.queryParam("type", queryType);
		}
		RestTestClient.RequestBodySpec request = this.client.post().uri(uri.build().toUriString());
		if (signature != null) {
			request = request.header("x-signature", signature);
		}
		if (requestId != null) {
			request = request.header("x-request-id", requestId);
		}
		if (body == null) {
			return request.exchange().returnResult(String.class);
		}
		return request.contentType(MediaType.APPLICATION_JSON).body(body).exchange().returnResult(String.class);
	}

	public static String defaultBody(String paymentId) {
		return "{\"action\":\"payment.updated\",\"type\":\"payment\",\"data\":{\"id\":\"" + paymentId + "\"}}";
	}

}
