package com.mangateca.api.order.application.payment;

import com.mangateca.api.inventory.InventoryReservations;
import com.mangateca.api.order.application.OrderDetail;
import com.mangateca.api.order.application.OrderLineCovers;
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
import com.mangateca.api.catalog.Money;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Inicia el pago asíncrono de una orden propia contra la pasarela en tres pasos (H09, H23):
 * <ol>
 * <li><b>TX1</b>: bloquea la orden ({@code FOR UPDATE}), resuelve idempotencia previa ({@code H23}) antes de validar
 * estado/plazo, registra un intento {@code REQUESTED} y libera el lock antes de salir a red.</li>
 * <li><b>HTTP</b>: invoca {@link PaymentGateway#charge} sin mantener transacciones ni conexiones abiertas; si falla, una
 * transacción corta elimina el {@code REQUESTED}.</li>
 * <li><b>TX2</b>: vuelve a bloquear la orden y promueve el intento a {@code PENDING}.</li>
 * </ol>
 */
@Service
@PreAuthorize("hasRole('CUSTOMER')")
public class OrderPaymentService {

	private static final Logger log = LoggerFactory.getLogger(OrderPaymentService.class);

	private final OrderRepository orderRepository;

	private final InventoryReservations inventoryReservations;

	private final PaymentGateway gateway;

	private final PaymentFingerprints fingerprints;

	private final TransactionTemplate transaction;

	private final Clock clock;

	private final OrderMetrics metrics;

	private final OrderLineCovers lineCovers;

	public OrderPaymentService(OrderRepository orderRepository, InventoryReservations inventoryReservations,
			PaymentGateway gateway, PaymentFingerprints fingerprints, PlatformTransactionManager transactionManager,
			Clock clock, OrderMetrics metrics, OrderLineCovers lineCovers) {
		this.lineCovers = lineCovers;
		this.orderRepository = orderRepository;
		this.inventoryReservations = inventoryReservations;
		this.gateway = gateway;
		this.fingerprints = fingerprints;
		this.transaction = new TransactionTemplate(transactionManager);
		this.clock = clock;
		this.metrics = metrics;
	}

	/**
	 * Inicia el cobro del total de la orden y deja un intento {@code PENDING}.
	 * @throws OrderNotFoundException si la orden no existe o es de otro cliente
	 * @throws OrderStatusConflictException si el plazo venció (la orden expira) o la orden no está pendiente
	 * @throws PaymentInProgressException si la orden ya tiene un intento activo con otra clave o un {@code REQUESTED}
	 * en vuelo
	 * @throws PaymentGatewayUnavailableException si la pasarela no responde
	 */
	public OrderDetail pay(PayOrderCommand command) {
		Reservation reservation = Objects.requireNonNull(this.transaction.execute(status -> reserve(command)));
		return switch (reservation) {
			case Reservation.AlreadyHandled(OrderDetail detail) -> detail;
			case Reservation.StatusConflict() -> throw new OrderStatusConflictException();
			case Reservation.InProgress() -> throw new PaymentInProgressException();
			case Reservation.Reserved reserved -> chargeAndComplete(command, reserved);
		};
	}

	private Reservation reserve(PayOrderCommand command) {
		Order order = this.orderRepository.findCustomerOrderForUpdate(command.orderId(), command.customerId())
			.orElseThrow(OrderNotFoundException::new);
		String chargeKey = this.fingerprints.chargeKey(command.customerId(), command.idempotencyKey());
		if (command.recoverRecordedAttempt()) {
			Optional<PaymentAttempt> recordedForKey = order.attemptByGatewayIdempotencyKey(chargeKey);
			if (recordedForKey.isPresent()) {
				if (recordedForKey.get().getResult() == PaymentAttemptResult.REQUESTED) {
					return new Reservation.InProgress();
				}
				return new Reservation.AlreadyHandled(this.lineCovers.apply(OrderDetail.of(order)));
			}
		}

		Instant now = this.clock.instant();
		if (order.isPaymentOverdue(now)) {
			order.cancel(CancellationReason.EXPIRED, now);
			this.inventoryReservations.release(order.getId(), order.quantitiesByProduct());
			this.metrics.cancelled(CancellationReason.EXPIRED);
			this.orderRepository.saveAndFlush(order);
			return new Reservation.StatusConflict();
		}
		if (order.getStatus() != OrderStatus.PENDING_PAYMENT) {
			return new Reservation.StatusConflict();
		}
		Optional<PaymentAttempt> active = order.activePayment();
		if (active.isPresent()) {
			if (active.get().getResult() != PaymentAttemptResult.REQUESTED
					&& chargeKey.equals(active.get().getGatewayIdempotencyKey())) {
				return new Reservation.AlreadyHandled(this.lineCovers.apply(OrderDetail.of(order)));
			}
			return new Reservation.InProgress();
		}

		PaymentAttempt requested = PaymentAttempt.requested(order.getTotal(), chargeKey, now);
		try {
			order.requestPayment(requested);
			this.orderRepository.saveAndFlush(order);
		}
		catch (OrderTransitionException ex) {
			return new Reservation.StatusConflict();
		}
		return new Reservation.Reserved(order.getId(), requested.getId(), order.getTotal(), chargeKey);
	}

	private OrderDetail chargeAndComplete(PayOrderCommand command, Reservation.Reserved reserved) {
		ChargeAccepted accepted;
		try {
			accepted = this.gateway.charge(
					new ChargeRequest(reserved.orderId(), reserved.amount(), command.paymentToken(), reserved.chargeKey()));
		}
		catch (RuntimeException | Error ex) {
			abortRequestedQuietly(reserved.orderId(), reserved.attemptId());
			throw ex;
		}
		return Objects.requireNonNull(this.transaction.execute(status -> {
			Order order = this.orderRepository.findForUpdate(reserved.orderId())
				.orElseThrow(OrderNotFoundException::new);
			order.completeRequestedPayment(reserved.attemptId(), accepted.paymentId());
			this.orderRepository.saveAndFlush(order);
			this.metrics.payment(PaymentAttemptResult.PENDING);
			return this.lineCovers.apply(OrderDetail.of(order));
		}));
	}

	private void abortRequestedQuietly(UUID orderId, UUID attemptId) {
		try {
			this.transaction.executeWithoutResult(status -> {
				Order order = this.orderRepository.findForUpdate(orderId).orElse(null);
				if (order != null && order.removeRequestedAttempt(attemptId)) {
					this.orderRepository.saveAndFlush(order);
				}
			});
		}
		catch (RuntimeException ex) {
			log.warn("No se pudo limpiar el intento REQUESTED {} de la orden {} ({})", attemptId, orderId,
					ex.getClass().getSimpleName());
		}
	}

	private sealed interface Reservation {

		record AlreadyHandled(OrderDetail detail) implements Reservation {
		}

		record StatusConflict() implements Reservation {
		}

		record InProgress() implements Reservation {
		}

		record Reserved(UUID orderId, UUID attemptId, Money amount, String chargeKey) implements Reservation {
		}

	}

}
