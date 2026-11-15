package com.mangateca.api.order.application.payment;

import com.mangateca.api.order.application.OrderMetrics;
import com.mangateca.api.order.domain.NotificationOutcome;
import com.mangateca.api.order.domain.Order;
import com.mangateca.api.order.domain.OrderRepository;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.domain.PaymentAttempt;
import com.mangateca.api.order.domain.PaymentAttemptRepository;
import com.mangateca.api.order.domain.PaymentAttemptResult;
import com.mangateca.api.order.domain.PaymentNotification;
import com.mangateca.api.order.domain.PaymentNotificationRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Procesa notificaciones de pago autenticadas por HMAC de forma idempotente (US1, US4, FR-023…FR-028, research R6).
 * Consulta el estado autoritativo en la pasarela fuera de la transacción de base de datos, bloquea la orden antes de
 * mutarla y registra siempre el resultado de la notificación dentro de la transacción.
 */
@Service
public class PaymentNotificationService {

	private final PaymentGateway gateway;

	private final PaymentAttemptRepository attemptRepository;

	private final OrderRepository orderRepository;

	private final PaymentNotificationRepository notificationRepository;

	private final TransactionTemplate transaction;

	private final Clock clock;

	private final OrderMetrics metrics;

	public PaymentNotificationService(PaymentGateway gateway, PaymentAttemptRepository attemptRepository,
			OrderRepository orderRepository, PaymentNotificationRepository notificationRepository,
			PlatformTransactionManager transactionManager, Clock clock, OrderMetrics metrics) {
		this.gateway = gateway;
		this.attemptRepository = attemptRepository;
		this.orderRepository = orderRepository;
		this.notificationRepository = notificationRepository;
		this.transaction = new TransactionTemplate(transactionManager);
		this.clock = clock;
		this.metrics = metrics;
	}

	/**
	 * Procesa la notificación {@code requestId} sobre {@code paymentId} y devuelve su resultado.
	 * @throws PaymentGatewayUnavailableException si la pasarela falla al consultar el pago o al reembolsar una
	 * aprobación tardía
	 */
	public NotificationOutcome process(String requestId, String paymentId) {
		Optional<GatewayPayment> found = this.gateway.findPayment(paymentId);
		return Objects.requireNonNull(this.transaction.execute(status -> {
			Instant now = this.clock.instant();
			if (found.isEmpty()) {
				this.notificationRepository.save(PaymentNotification.unknown(requestId, paymentId, now));
				this.metrics.notification(NotificationOutcome.UNKNOWN);
				return NotificationOutcome.UNKNOWN;
			}
			Optional<UUID> orderId = this.attemptRepository.findOrderIdByGatewayReference(paymentId);
			if (orderId.isEmpty()) {
				this.notificationRepository.save(PaymentNotification.unknown(requestId, paymentId, now));
				this.metrics.notification(NotificationOutcome.UNKNOWN);
				return NotificationOutcome.UNKNOWN;
			}
			Order order = this.orderRepository.findForUpdate(orderId.get())
				.orElseThrow(() -> new IllegalStateException("orden inexistente para el intento: " + paymentId));
			PaymentAttempt attempt = order.getPaymentAttempts()
				.stream()
				.filter(a -> a.getGatewayReference().equals(paymentId))
				.findFirst()
				.orElseThrow(() -> new IllegalStateException("intento inexistente en la orden: " + paymentId));

			GatewayPaymentStatus gatewayStatus = found.get().status();
			if (attempt.getResult() != PaymentAttemptResult.PENDING
					|| gatewayStatus == GatewayPaymentStatus.PENDING) {
				this.notificationRepository
					.save(PaymentNotification.duplicate(requestId, paymentId, attempt.getId(), now));
				this.metrics.notification(NotificationOutcome.DUPLICATE);
				return NotificationOutcome.DUPLICATE;
			}

			applyResolution(order, attempt, paymentId, gatewayStatus, now);
			this.notificationRepository.save(PaymentNotification.applied(requestId, paymentId, attempt.getId(), now));
			this.metrics.notification(NotificationOutcome.APPLIED);
			return NotificationOutcome.APPLIED;
		}));
	}

	private void applyResolution(Order order, PaymentAttempt attempt, String paymentId,
			GatewayPaymentStatus gatewayStatus, Instant now) {
		switch (gatewayStatus) {
			case APPROVED -> {
				if (order.getStatus() == OrderStatus.PENDING_PAYMENT) {
					order.approvePayment(paymentId, now);
				}
				else {
					String refundReference = this.gateway.refund(
							RefundRequest.forAttempt(order.getId(), attempt.getId(), paymentId, attempt.getAmount()));
					order.approveLatePayment(paymentId, refundReference, now);
				}
				this.metrics.payment(PaymentAttemptResult.APPROVED);
			}
			case DECLINED -> {
				order.declinePayment(paymentId, now);
				this.metrics.payment(PaymentAttemptResult.DECLINED);
			}
			case PENDING -> throw new IllegalStateException("PENDING ya fue tratado como DUPLICATE");
		}
	}

}
