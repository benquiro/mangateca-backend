package com.mangateca.api.order.application.payment;

import com.mangateca.api.inventory.InventoryReservations;
import com.mangateca.api.order.application.OrderDetail;
import com.mangateca.api.order.application.OrderMetrics;
import com.mangateca.api.order.application.OrderNotFoundException;
import com.mangateca.api.order.application.OrderStatusConflictException;
import com.mangateca.api.order.application.idempotency.PaymentFingerprints;
import com.mangateca.api.order.domain.CancellationReason;
import com.mangateca.api.order.domain.Order;
import com.mangateca.api.order.domain.OrderRepository;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.domain.OrderTransitionException;
import com.mangateca.api.order.domain.PaymentAttempt;
import com.mangateca.api.order.domain.PaymentAttemptResult;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Inicia el pago asíncrono de una orden propia contra la pasarela (US1, FR-001…FR-007, R8). La orden se bloquea
 * ({@code FOR UPDATE}) antes de cualquier comprobación: si ya existe un intento pendiente con la misma clave de cobro,
 * devuelve su detalle sin volver a cobrar; si existe con otra clave, rechaza con {@link PaymentInProgressException}.
 * <p>
 * Invariante: {@link OrderStatusConflictException} está en {@code noRollbackFor} porque puede expirar la orden vencida
 * y liberar su stock. {@link PaymentGatewayUnavailableException} revierte: no queda intento (FR-007).
 */
@Service
@PreAuthorize("hasRole('CUSTOMER')")
public class OrderPaymentService {

	private final OrderRepository orderRepository;

	private final InventoryReservations inventoryReservations;

	private final PaymentGateway gateway;

	private final PaymentFingerprints fingerprints;

	private final Clock clock;

	private final OrderMetrics metrics;

	public OrderPaymentService(OrderRepository orderRepository, InventoryReservations inventoryReservations,
			PaymentGateway gateway, PaymentFingerprints fingerprints, Clock clock, OrderMetrics metrics) {
		this.orderRepository = orderRepository;
		this.inventoryReservations = inventoryReservations;
		this.gateway = gateway;
		this.fingerprints = fingerprints;
		this.clock = clock;
		this.metrics = metrics;
	}

	/**
	 * Inicia el cobro del total de la orden y deja un intento {@code PENDING}.
	 * @throws OrderNotFoundException si la orden no existe o es de otro cliente
	 * @throws OrderStatusConflictException si el plazo venció (la orden expira) o la orden no está pendiente
	 * @throws PaymentInProgressException si la orden ya tiene un intento pendiente con otra clave
	 * @throws PaymentGatewayUnavailableException si la pasarela no responde
	 */
	@Transactional(noRollbackFor = { OrderStatusConflictException.class, PaymentInProgressException.class })
	public OrderDetail pay(PayOrderCommand command) {
		Order order = this.orderRepository.findCustomerOrderForUpdate(command.orderId(), command.customerId())
			.orElseThrow(OrderNotFoundException::new);
		Instant now = this.clock.instant();
		if (order.isPaymentOverdue(now)) {
			order.cancel(CancellationReason.EXPIRED, now);
			this.inventoryReservations.release(order.getId(), order.quantitiesByProduct());
			this.metrics.cancelled(CancellationReason.EXPIRED);
			throw new OrderStatusConflictException();
		}
		if (order.getStatus() != OrderStatus.PENDING_PAYMENT) {
			throw new OrderStatusConflictException();
		}

		String chargeKey = this.fingerprints.chargeKey(command.customerId(), command.idempotencyKey());
		Optional<PaymentAttempt> pending = order.pendingPayment();
		if (pending.isPresent()) {
			if (chargeKey.equals(pending.get().getGatewayIdempotencyKey())) {
				return OrderDetail.of(order);
			}
			throw new PaymentInProgressException();
		}

		ChargeAccepted accepted = this.gateway
			.charge(new ChargeRequest(order.getId(), order.getTotal(), command.paymentToken(), chargeKey));
		Instant attemptedAt = this.clock.instant();
		try {
			order.startPayment(PaymentAttempt.pending(order.getTotal(), accepted.paymentId(), chargeKey, attemptedAt));
		}
		catch (OrderTransitionException ex) {
			throw new OrderStatusConflictException();
		}
		this.metrics.payment(PaymentAttemptResult.PENDING);
		return OrderDetail.of(order);
	}

}
