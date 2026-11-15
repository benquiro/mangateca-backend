package com.mangateca.api.order.payment;

import com.mangateca.api.order.application.payment.ChargeAccepted;
import com.mangateca.api.order.application.payment.ChargeRequest;
import com.mangateca.api.order.application.payment.GatewayPayment;
import com.mangateca.api.order.application.payment.GatewayPaymentStatus;
import com.mangateca.api.order.application.payment.PaymentGateway;
import com.mangateca.api.order.application.payment.PaymentGatewayUnavailableException;
import com.mangateca.api.order.application.payment.RefundRequest;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import java.time.Clock;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Pasarela simulada asíncrona (FR-019, FR-031, R2): responde al cobro con {@link ChargeAccepted} y encola las
 * notificaciones firmadas según el token de prueba. Deduplica por clave de cobro sin volver a cobrar ni notificar.
 * Nunca registra ni guarda el token del medio de pago (FR-039). Solo se registra si {@code mangateca.payments.gateway}
 * vale {@code simulated} (H01).
 */
@Component
@ConditionalOnProperty(name = "mangateca.payments.gateway", havingValue = "simulated")
public class SimulatedPaymentGateway implements PaymentGateway {

	public static final String DECLINED_TOKEN = "tok_declined";

	public static final String TIMEOUT_TOKEN = "tok_timeout";

	public static final String PENDING_TOKEN = "tok_pending";

	public static final String DUPLICATE_WEBHOOK_TOKEN = "tok_duplicate_webhook";

	private static final String REFERENCE_PREFIX = "sim_";

	private static final String OBSERVATION_NAME = "mangateca.payment.gateway";

	private final SimulatedNotificationQueue queue;

	private final WebhookSigner signer;

	private final Clock clock;

	private final ObservationRegistry observations;

	private final ConcurrentHashMap<String, ChargeAccepted> acceptedByKey = new ConcurrentHashMap<>();

	private final ConcurrentHashMap<String, GatewayPayment> paymentsById = new ConcurrentHashMap<>();

	private final ConcurrentHashMap<String, AtomicInteger> chargeCounts = new ConcurrentHashMap<>();

	private final ConcurrentHashMap<String, String> refundsByKey = new ConcurrentHashMap<>();

	private final ConcurrentHashMap<String, AtomicInteger> refundCounts = new ConcurrentHashMap<>();

	public SimulatedPaymentGateway(SimulatedNotificationQueue queue, WebhookSigner signer, Clock clock) {
		this(queue, signer, clock, ObservationRegistry.NOOP);
	}

	@Autowired
	public SimulatedPaymentGateway(SimulatedNotificationQueue queue, WebhookSigner signer, Clock clock,
			ObservationRegistry observations) {
		this.queue = queue;
		this.signer = signer;
		this.clock = clock;
		this.observations = observations;
	}

	@Override
	public ChargeAccepted charge(ChargeRequest request) {
		return Observation.createNotStarted(OBSERVATION_NAME, this.observations)
			.lowCardinalityKeyValue("operation", "charge")
			.observe(() -> {
				ChargeAccepted existing = this.acceptedByKey.get(request.idempotencyKey());
				if (existing != null) {
					return existing;
				}
				return this.acceptedByKey.computeIfAbsent(request.idempotencyKey(),
						key -> createCharge(key, request.paymentToken()));
			});
	}

	@Override
	public Optional<GatewayPayment> findPayment(String paymentId) {
		return Observation.createNotStarted(OBSERVATION_NAME, this.observations)
			.lowCardinalityKeyValue("operation", "find")
			.observe(() -> Optional.ofNullable(this.paymentsById.get(paymentId)));
	}

	@Override
	public String refund(RefundRequest request) {
		Objects.requireNonNull(request, "request");
		return Objects.requireNonNull(Observation.createNotStarted(OBSERVATION_NAME, this.observations)
			.lowCardinalityKeyValue("operation", "refund")
			.observe(() -> {
				String existing = this.refundsByKey.get(request.idempotencyKey());
				if (existing != null) {
					return existing;
				}
				return this.refundsByKey.computeIfAbsent(request.idempotencyKey(), this::createRefund);
			}));
	}

	private String createRefund(String idempotencyKey) {
		this.refundCounts.computeIfAbsent(idempotencyKey, _ -> new AtomicInteger()).incrementAndGet();
		return REFERENCE_PREFIX + UUID.randomUUID();
	}

	public int chargeCount(String idempotencyKey) {
		AtomicInteger count = this.chargeCounts.get(idempotencyKey);
		return count == null ? 0 : count.get();
	}

	public int refundCount(String idempotencyKey) {
		AtomicInteger count = this.refundCounts.get(idempotencyKey);
		return count == null ? 0 : count.get();
	}

	private ChargeAccepted createCharge(String idempotencyKey, String paymentToken) {
		if (TIMEOUT_TOKEN.equals(paymentToken)) {
			throw new PaymentGatewayUnavailableException();
		}
		this.chargeCounts.computeIfAbsent(idempotencyKey, _ -> new AtomicInteger()).incrementAndGet();
		String paymentId = REFERENCE_PREFIX + UUID.randomUUID();
		GatewayPaymentStatus finalStatus;
		int notificationCount;
		switch (paymentToken) {
			case DECLINED_TOKEN -> {
				finalStatus = GatewayPaymentStatus.DECLINED;
				notificationCount = 1;
			}
			case PENDING_TOKEN -> {
				finalStatus = GatewayPaymentStatus.PENDING;
				notificationCount = 0;
			}
			case DUPLICATE_WEBHOOK_TOKEN -> {
				finalStatus = GatewayPaymentStatus.APPROVED;
				notificationCount = 2;
			}
			default -> {
				finalStatus = GatewayPaymentStatus.APPROVED;
				notificationCount = 1;
			}
		}
		this.paymentsById.put(paymentId, new GatewayPayment(paymentId, finalStatus));
		long ts = this.clock.instant().toEpochMilli();
		String body = "{\"action\":\"payment.updated\",\"type\":\"payment\",\"data\":{\"id\":\"" + paymentId + "\"}}";
		for (int i = 0; i < notificationCount; i++) {
			String requestId = UUID.randomUUID().toString();
			String signature = this.signer.sign(paymentId, requestId, ts);
			this.queue.enqueue(new SimulatedNotification(paymentId, requestId, ts, signature, body));
		}
		return new ChargeAccepted(paymentId);
	}

}
