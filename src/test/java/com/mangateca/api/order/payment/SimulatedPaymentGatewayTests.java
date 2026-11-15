package com.mangateca.api.order.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mangateca.api.order.application.payment.ChargeAccepted;
import com.mangateca.api.order.application.payment.ChargeRequest;
import com.mangateca.api.order.application.payment.GatewayPayment;
import com.mangateca.api.order.application.payment.GatewayPaymentStatus;
import com.mangateca.api.order.application.payment.PaymentGatewayUnavailableException;
import com.mangateca.api.order.application.payment.RefundRequest;
import com.mangateca.api.order.web.WebhookSignatureVerifier;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SimulatedPaymentGatewayTests {

	private static final String SECRET = "test-webhook-secret-not-for-production-32b";

	private static final Instant NOW = Instant.parse("2026-11-14T15:00:00Z");

	private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

	private final SimulatedNotificationQueue queue = new SimulatedNotificationQueue();

	private final WebhookSigner signer = new WebhookSigner(SECRET);

	private final WebhookSignatureVerifier verifier = new WebhookSignatureVerifier(SECRET, CLOCK);

	private final SimulatedPaymentGateway gateway = new SimulatedPaymentGateway(queue, signer, CLOCK);

	@Test
	@DisplayName("FR-031: tok_ok (otro token) → sim_<uuid>, APPROVED al consultar, 1 notificación verificable")
	void approvesDefaultTokenAndQueuesOneSignedNotification() {
		ChargeAccepted accepted = gateway.charge(new ChargeRequest(UUID.randomUUID(), BigDecimal.valueOf(3000), "tok_ok", "k-ok"));

		assertThat(accepted.paymentId()).startsWith("sim_").hasSizeLessThanOrEqualTo(64);
		assertThat(gateway.findPayment(accepted.paymentId()))
			.contains(new GatewayPayment(accepted.paymentId(), GatewayPaymentStatus.APPROVED));
		List<SimulatedNotification> notifications = queue.drain();
		assertThat(notifications).singleElement().satisfies(n -> {
			assertThat(n.paymentId()).isEqualTo(accepted.paymentId());
			assertThat(n.ts()).isEqualTo(NOW.toEpochMilli());
			assertThat(n.body()).isEqualTo(
					"{\"action\":\"payment.updated\",\"type\":\"payment\",\"data\":{\"id\":\"" + accepted.paymentId() + "\"}}");
			assertThat(verifier.verify(n.signature(), n.requestId(), n.paymentId())).isTrue();
		});
	}

	@Test
	@DisplayName("FR-031: tok_declined → DECLINED al consultar y 1 notificación")
	void declinesTokDeclined() {
		ChargeAccepted accepted = gateway.charge(
				new ChargeRequest(UUID.randomUUID(), BigDecimal.valueOf(3000), "tok_declined", "k-dec"));

		assertThat(gateway.findPayment(accepted.paymentId()))
			.contains(new GatewayPayment(accepted.paymentId(), GatewayPaymentStatus.DECLINED));
		assertThat(queue.drain()).hasSize(1);
	}

	@Test
	@DisplayName("FR-031: tok_timeout → PaymentGatewayUnavailableException sin registrar cobro ni notificaciones")
	void timesOutWithoutRecordingCharge() {
		assertThatThrownBy(() -> gateway.charge(
				new ChargeRequest(UUID.randomUUID(), BigDecimal.valueOf(3000), "tok_timeout", "k-to")))
			.isInstanceOf(PaymentGatewayUnavailableException.class);
		assertThat(gateway.chargeCount("k-to")).isZero();
		assertThat(queue.drain()).isEmpty();
	}

	@Test
	@DisplayName("FR-031: tok_pending → PENDING siempre y 0 notificaciones")
	void keepsTokPendingWithoutNotifications() {
		ChargeAccepted accepted = gateway.charge(
				new ChargeRequest(UUID.randomUUID(), BigDecimal.valueOf(3000), "tok_pending", "k-pend"));

		assertThat(gateway.findPayment(accepted.paymentId()))
			.contains(new GatewayPayment(accepted.paymentId(), GatewayPaymentStatus.PENDING));
		assertThat(queue.drain()).isEmpty();
	}

	@Test
	@DisplayName("FR-031: tok_duplicate_webhook → APPROVED y 2 notificaciones con x-request-id distintos")
	void queuesTwoDistinctNotificationsForDuplicateWebhookToken() {
		ChargeAccepted accepted = gateway.charge(
				new ChargeRequest(UUID.randomUUID(), BigDecimal.valueOf(3000), "tok_duplicate_webhook", "k-dup"));

		assertThat(gateway.findPayment(accepted.paymentId()))
			.contains(new GatewayPayment(accepted.paymentId(), GatewayPaymentStatus.APPROVED));
		List<SimulatedNotification> notifications = queue.drain();
		assertThat(notifications).hasSize(2);
		assertThat(notifications.get(0).paymentId()).isEqualTo(accepted.paymentId());
		assertThat(notifications.get(1).paymentId()).isEqualTo(accepted.paymentId());
		assertThat(notifications.get(0).requestId()).isNotEqualTo(notifications.get(1).requestId());
		assertThat(verifier.verify(notifications.get(0).signature(), notifications.get(0).requestId(), accepted.paymentId()))
			.isTrue();
		assertThat(verifier.verify(notifications.get(1).signature(), notifications.get(1).requestId(), accepted.paymentId()))
			.isTrue();
	}

	@Test
	@DisplayName("FR-019: clave de cobro repetida devuelve mismo paymentId, sin nuevo cobro ni notificación")
	void deduplicatesByChargeIdempotencyKey() {
		UUID orderId = UUID.randomUUID();
		ChargeAccepted first = gateway.charge(new ChargeRequest(orderId, BigDecimal.valueOf(3000), "tok_ok", "k-same"));
		List<SimulatedNotification> firstBatch = queue.drain();

		ChargeAccepted second = gateway.charge(new ChargeRequest(orderId, BigDecimal.valueOf(3000), "tok_ok", "k-same"));

		assertThat(second).isEqualTo(first);
		assertThat(gateway.chargeCount("k-same")).isEqualTo(1);
		assertThat(firstBatch).hasSize(1);
		assertThat(queue.drain()).isEmpty();
	}

	@Test
	@DisplayName("contracts/simulator.md / H02: findPayment desconocido → vacío; refund repetido con la misma clave devuelve la misma referencia sin duplicar")
	void handlesUnknownPaymentAndIdempotentRefund() {
		assertThat(gateway.findPayment("sim_unknown")).isEmpty();
		UUID orderId = UUID.randomUUID();
		RefundRequest request = new RefundRequest(orderId, "sim_1", BigDecimal.valueOf(3000), "ref-key-1");

		String first = gateway.refund(request);
		String retry = gateway.refund(request);
		String other = gateway.refund(new RefundRequest(orderId, "sim_1", BigDecimal.valueOf(3000), "ref-key-2"));

		assertThat(first).startsWith("sim_");
		assertThat(retry).isEqualTo(first);
		assertThat(other).startsWith("sim_").isNotEqualTo(first);
		assertThat(gateway.refundCount("ref-key-1")).isEqualTo(1);
		assertThat(gateway.refundCount("ref-key-2")).isEqualTo(1);
	}
}
