package com.mangateca.api.order.application;

import com.mangateca.api.inventory.InventoryReservations;
import com.mangateca.api.order.domain.CancellationReason;
import com.mangateca.api.order.domain.Order;
import com.mangateca.api.order.domain.OrderRepository;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.domain.OrderTransitionException;
import com.mangateca.api.order.domain.PaymentAttempt;
import com.mangateca.api.order.domain.PaymentAttemptResult;
import java.time.Clock;
import java.time.Instant;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Paga una orden propia con la pasarela (US2, research R6). La orden se bloquea ({@code FOR UPDATE}) antes de
 * cualquier comprobación: dos pagos simultáneos se serializan y el segundo ve la orden {@code PAID} sin cobrar.
 * <p>
 * Invariante: {@link PaymentDeclinedException} y {@link OrderStatusConflictException} están en
 * {@code noRollbackFor} porque solo se lanzan con el agregado en un estado final consistente (intento rechazado
 * registrado, u orden expirada con su stock liberado, o sin cambios). {@link PaymentGatewayUnavailableException} sí
 * revierte: no queda intento y la orden sigue pendiente (FR-012). Nunca registra el token de pago.
 */
@Service
@PreAuthorize("hasRole('CUSTOMER')")
public class OrderPaymentService {

	private final OrderRepository orderRepository;

	private final InventoryReservations inventoryReservations;

	private final PaymentGateway gateway;

	private final Clock clock;

	private final OrderMetrics metrics;

	public OrderPaymentService(OrderRepository orderRepository, InventoryReservations inventoryReservations,
			PaymentGateway gateway, Clock clock, OrderMetrics metrics) {
		this.orderRepository = orderRepository;
		this.inventoryReservations = inventoryReservations;
		this.gateway = gateway;
		this.clock = clock;
		this.metrics = metrics;
	}

	/**
	 * Cobra el total de la orden; aprobado la deja {@code PAID}.
	 * @throws OrderNotFoundException si la orden no existe o es de otro cliente
	 * @throws OrderStatusConflictException si el plazo venció (la orden expira) o la orden no está pendiente
	 * @throws PaymentDeclinedException si la pasarela rechazó el pago (el intento queda registrado)
	 * @throws PaymentGatewayUnavailableException si la pasarela no responde
	 */
	@Transactional(noRollbackFor = { PaymentDeclinedException.class, OrderStatusConflictException.class })
	public OrderDetail pay(PayOrderCommand command) {
		Order order = orderRepository.findCustomerOrderForUpdate(command.orderId(), command.customerId())
			.orElseThrow(OrderNotFoundException::new);
		Instant now = clock.instant();
		if (order.isPaymentOverdue(now)) {
			order.cancel(CancellationReason.EXPIRED, now);
			inventoryReservations.release(order.getId(), order.quantitiesByProduct());
			metrics.cancelled(CancellationReason.EXPIRED);
			throw new OrderStatusConflictException();
		}
		if (order.getStatus() != OrderStatus.PENDING_PAYMENT) {
			throw new OrderStatusConflictException();
		}

		PaymentResult result = gateway.charge(order.getId(), order.getTotal(), command.paymentToken());
		Instant attemptedAt = clock.instant();
		try {
			switch (result) {
				case PaymentResult.Approved approved -> {
					order.recordPayment(PaymentAttempt.of(PaymentAttemptResult.APPROVED, order.getTotal(),
							approved.reference(), attemptedAt));
					metrics.payment(PaymentAttemptResult.APPROVED);
				}
				case PaymentResult.Declined declined -> {
					order.recordPayment(PaymentAttempt.of(PaymentAttemptResult.DECLINED, order.getTotal(),
							declined.reference(), attemptedAt));
					metrics.payment(PaymentAttemptResult.DECLINED);
					throw new PaymentDeclinedException();
				}
			}
		}
		catch (OrderTransitionException ex) {
			throw new OrderStatusConflictException();
		}
		return OrderDetail.of(order);
	}

}
