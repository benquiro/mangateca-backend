package com.mangateca.api.order.application.admin;

import com.mangateca.api.identity.UserDisplayNames;
import com.mangateca.api.inventory.InventoryReservations;
import com.mangateca.api.mail.EmailSender;
import com.mangateca.api.order.OrderShipmentRecorded;
import com.mangateca.api.order.OrderStatusChangedByAdmin;
import com.mangateca.api.order.application.OrderDetail;
import com.mangateca.api.order.application.OrderLineCovers;
import com.mangateca.api.order.application.OrderMetrics;
import com.mangateca.api.order.application.OrderNotFoundException;
import com.mangateca.api.order.application.OrderStatusConflictException;
import com.mangateca.api.order.application.OrderSummary;
import com.mangateca.api.order.application.lifecycle.OrderCancellationService;
import com.mangateca.api.order.application.payment.PaymentGateway;
import com.mangateca.api.order.application.payment.PaymentGatewayUnavailableException;
import com.mangateca.api.order.application.payment.RefundRequest;
import com.mangateca.api.order.application.query.OrderSearchCriteria;
import com.mangateca.api.order.domain.AdminActor;
import com.mangateca.api.order.domain.CancellationReason;
import com.mangateca.api.order.domain.Order;
import com.mangateca.api.order.domain.OrderRepository;
import com.mangateca.api.order.domain.OrderSpecifications;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.domain.OrderTransitionException;
import com.mangateca.api.order.domain.PaymentAttempt;
import com.mangateca.api.order.domain.Shipment;
import com.mangateca.api.order.domain.StatusNote;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Gestión de órdenes por el administrador (US6 de la 007, 008): listado y detalle de todas las órdenes, avance del
 * despacho {@code PAID → SHIPPED → DELIVERED} y cancelación con reembolso. El cambio de estado bloquea la orden
 * ({@code FOR UPDATE}) antes de comprobarla, igual que toda escritura de órdenes (research R9 de la 007, R12 de la 008).
 * Nunca registra la nota ni correos.
 * <p>
 * Invariante: {@link OrderStatusConflictException} está en {@code noRollbackFor} porque solo se lanza con la orden sin
 * cambios o expirada con su stock liberado, y esa expiración debe persistir (FR-006), igual que en
 * {@link OrderCancellationService}.
 */
@Service
@PreAuthorize("hasRole('ADMIN')")
public class AdminOrderService {

	private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt", "id");

	private final OrderRepository orderRepository;

	private final PaymentGateway paymentGateway;

	private final InventoryReservations inventoryReservations;

	private final Clock clock;

	private final OrderMetrics metrics;

	private final ApplicationEventPublisher events;

	private final EmailSender emailSender;

	private final ShipmentEmails shipmentEmails;

	private final UserDisplayNames userDisplayNames;

	private final TransactionTemplate transaction;

	private final OrderLineCovers lineCovers;

	public AdminOrderService(OrderRepository orderRepository, PaymentGateway paymentGateway,
			InventoryReservations inventoryReservations, PlatformTransactionManager transactionManager, Clock clock,
			OrderMetrics metrics, ApplicationEventPublisher events, EmailSender emailSender,
			ShipmentEmails shipmentEmails, UserDisplayNames userDisplayNames, OrderLineCovers lineCovers) {
		this.lineCovers = lineCovers;
		this.userDisplayNames = userDisplayNames;
		this.orderRepository = orderRepository;
		this.paymentGateway = paymentGateway;
		this.inventoryReservations = inventoryReservations;
		this.transaction = new TransactionTemplate(transactionManager);
		this.clock = clock;
		this.metrics = metrics;
		this.events = events;
		this.emailSender = emailSender;
		this.shipmentEmails = shipmentEmails;
	}

	/**
	 * Órdenes de todos los clientes que cumplen todos los filtros presentes, de la más reciente a la más antigua (FR-007,
	 * FR-009): 1 consulta más 1 {@code count}.
	 */
	@Transactional(readOnly = true)
	public Page<OrderSummary> list(OrderSearchCriteria criteria, int page, int size) {
		PageRequest pageable = PageRequest.of(page, size, NEWEST_FIRST);
		Page<Order> found = orderRepository.findAll(OrderSpecifications.of(criteria.statuses(), criteria.customer(),
				criteria.createdFrom(), criteria.createdToExclusive()), pageable);
		Set<UUID> customerIds = found.getContent().stream().map(Order::getCustomerId).collect(Collectors.toSet());
		Map<UUID, String> names = customerIds.isEmpty() ? Map.of() : userDisplayNames.findByIds(customerIds);
		return found.map(order -> OrderSummary.of(order, resolveCustomerName(order, names)));
	}

	/**
	 * Detalle de cualquier orden.
	 * @throws OrderNotFoundException si no existe
	 */
	@Transactional(readOnly = true)
	public OrderDetail get(UUID orderId) {
		Order order = orderRepository.findById(orderId).orElseThrow(OrderNotFoundException::new);
		return withCustomerMetadata(order, OrderDetail.ofWithCorrections(order));
	}

	private OrderDetail withCustomerMetadata(Order order, OrderDetail detail) {
		Map<UUID, String> names = userDisplayNames.findByIds(Set.of(order.getCustomerId()));
		long count = orderRepository.countByCustomerId(order.getCustomerId());
		return this.lineCovers.apply(detail.withCustomerMetadata(resolveCustomerName(order, names), count));
	}

	private static String resolveCustomerName(Order order, Map<UUID, String> names) {
		String displayName = names.get(order.getCustomerId());
		if (displayName != null && !displayName.isBlank() && !"__test_token_user__".equals(displayName)) {
			return displayName;
		}
		return order.getShippingAddress().recipient();
	}

	/**
	 * Cambio de estado administrativo con autor (FR-011). {@code Advance}: {@code SHIPPED} desde {@code PAID} o
	 * {@code DELIVERED} desde {@code SHIPPED}, con nota opcional. {@code Cancel}: desde {@code PENDING_PAYMENT} o
	 * {@code PAID} con motivo {@code ADMIN}, reembolso del total si estaba pagada y devolución del stock una sola vez
	 * (FR-001, FR-002, FR-005).
	 * @throws OrderNotFoundException si la orden no existe
	 * @throws OrderStatusConflictException si la transición no está permitida desde el estado vigente, si al cancelar
	 * el estado vigente no es {@code expectedStatus} (la orden no cambia) o si el plazo de pago venció (la orden expira)
	 * @throws PaymentGatewayUnavailableException si la pasarela no puede reembolsar (la transacción revierte)
	 * @throws IllegalArgumentException si el destino del avance no es {@code SHIPPED} ni {@code DELIVERED} (el
	 * controlador ya lo valida)
	 */
	public OrderDetail changeStatus(AdminStatusChangeCommand command) {
		return switch (command) {
			case AdminStatusChangeCommand.Advance advance ->
				Objects.requireNonNull(transaction.execute(status -> advance(advance)));
			case AdminStatusChangeCommand.Cancel cancel -> cancel(cancel);
		};
	}

	/**
	 * Orden de comprobación de research R12 y aislamiento HTTP (H09):
	 * TX1 (404 → plazo vencido → {@code expectedStatus} → cancelación sin pasarela o preparación de reembolso) → HTTP
	 * {@link PaymentGateway#refund} sin lock {@code FOR UPDATE} → TX2 (cierre idempotente y liberación de stock).
	 */
	private OrderDetail cancel(AdminStatusChangeCommand.Cancel command) {
		CancelPreparation prep = Objects.requireNonNull(transaction.execute(status -> prepareCancel(command)));
		return switch (prep) {
			case CancelPreparation.Completed(OrderDetail detail) -> detail;
			case CancelPreparation.Conflict() -> throw new OrderStatusConflictException();
			case CancelPreparation.NeedsRefund(StatusNote note, RefundRequest refundRequest) -> {
				String refundReference = paymentGateway.refund(refundRequest);
				CancelPreparation.Outcome outcome = Objects
					.requireNonNull(transaction.execute(status -> finalizePaidCancel(command, note, refundReference)));
				if (outcome instanceof CancelPreparation.Completed(OrderDetail detail)) {
					yield detail;
				}
				throw new OrderStatusConflictException();
			}
		};
	}

	private CancelPreparation prepareCancel(AdminStatusChangeCommand.Cancel command) {
		Order order = orderRepository.findForUpdate(command.orderId()).orElseThrow(OrderNotFoundException::new);
		Instant now = clock.instant();
		if (order.isPaymentOverdue(now)) {
			order.cancel(CancellationReason.EXPIRED, now);
			inventoryReservations.release(order.getId(), order.quantitiesByProduct());
			metrics.cancelled(CancellationReason.EXPIRED);
			orderRepository.saveAndFlush(order);
			return new CancelPreparation.Conflict();
		}
		if (order.getStatus() != command.expectedStatus()) {
			return new CancelPreparation.Conflict();
		}
		StatusNote note = new StatusNote(command.note());
		OrderStatus previous = order.getStatus();
		if (previous == OrderStatus.PAID) {
			PaymentAttempt approved = order.approvedPayment()
				.orElseThrow(() -> new IllegalStateException("orden pagada sin pago aprobado"));
			RefundRequest refundRequest = RefundRequest.forAttempt(order.getId(), approved.getId(),
					approved.getGatewayReference(), order.getTotal());
			return new CancelPreparation.NeedsRefund(note, refundRequest);
		}
		try {
			order.cancelByAdmin(command.by(), note, null, now);
		}
		catch (OrderTransitionException ex) {
			return new CancelPreparation.Conflict();
		}
		return new CancelPreparation.Completed(
				recordAdminCancellation(order, command.by(), note, previous, null, now));
	}

	private CancelPreparation.Outcome finalizePaidCancel(AdminStatusChangeCommand.Cancel command, StatusNote note,
			String refundReference) {
		Order order = orderRepository.findForUpdate(command.orderId()).orElseThrow(OrderNotFoundException::new);
		if (order.getStatus() != OrderStatus.PAID) {
			return new CancelPreparation.Conflict();
		}
		Instant now = clock.instant();
		OrderStatus previous = order.getStatus();
		try {
			order.cancelByAdmin(command.by(), note, refundReference, now);
		}
		catch (OrderTransitionException ex) {
			return new CancelPreparation.Conflict();
		}
		return new CancelPreparation.Completed(
				recordAdminCancellation(order, command.by(), note, previous, refundReference, now));
	}

	private OrderDetail recordAdminCancellation(Order order, AdminActor actor, StatusNote note, OrderStatus previous,
			@Nullable String refundReference, Instant now) {
		inventoryReservations.release(order.getId(), order.quantitiesByProduct());
		metrics.cancelled(CancellationReason.ADMIN);
		events.publishEvent(new OrderStatusChangedByAdmin(order.getId(), previous.name(), OrderStatus.CANCELLED.name(),
				note.value(), refundReference, actor.id(), actor.email(), now));
		return withCustomerMetadata(order, OrderDetail.of(order));
	}

	private sealed interface CancelPreparation {

		sealed interface Outcome extends CancelPreparation {
		}

		record Completed(OrderDetail detail) implements Outcome {
		}

		record Conflict() implements Outcome {
		}

		record NeedsRefund(StatusNote note, RefundRequest refundRequest) implements CancelPreparation {
		}

	}

	private OrderDetail advance(AdminStatusChangeCommand.Advance command) {
		Order order = orderRepository.findForUpdate(command.orderId()).orElseThrow(OrderNotFoundException::new);
		Instant now = clock.instant();
		@Nullable StatusNote note = command.note() == null ? null : new StatusNote(command.note());
		OrderStatus previous = order.getStatus();
		@Nullable ShipmentData shipmentData = command.shipment();
		try {
			switch (command.target()) {
				case SHIPPED -> {
					ShipmentData data = Objects.requireNonNull(shipmentData);
					order.ship(command.by(), Shipment.of(data.carrier(), data.trackingNumber(), now), note, now);
					orderRepository.save(order);
				}
				case DELIVERED -> order.deliver(command.by(), note, now);
				default -> throw new IllegalArgumentException("Estado destino no admitido: " + command.target());
			}
		}
		catch (OrderTransitionException ex) {
			throw new OrderStatusConflictException();
		}
		events.publishEvent(new OrderStatusChangedByAdmin(order.getId(), previous.name(), order.getStatus().name(),
				note == null ? null : note.value(), null, command.by().id(), command.by().email(), now));
		if (command.target() == OrderStatus.SHIPPED) {
			ShipmentData data = Objects.requireNonNull(shipmentData);
			events.publishEvent(new OrderShipmentRecorded(order.getId(), null, data.auditValue(), command.by().id(),
					command.by().email(), now));
			emailSender.send(shipmentEmails.shipped(order));
		}
		OrderDetail detail = command.target() == OrderStatus.DELIVERED ? OrderDetail.ofWithCorrections(order)
				: OrderDetail.of(order);
		return withCustomerMetadata(order, detail);
	}

	/**
	 * Corrige transportista o número de guía de una orden {@code SHIPPED} (FR-022..FR-025). Si coinciden con los
	 * valores vigentes responde sin cambios ni correo; si cambian guarda, audita {@code ORDER_SHIPMENT} y envía correo
	 * {@code ORDER_SHIPPED} tras confirmar.
	 * @throws OrderNotFoundException si la orden no existe
	 * @throws OrderStatusConflictException si la orden no está en estado {@code SHIPPED}
	 */
	@Transactional(noRollbackFor = OrderStatusConflictException.class)
	public OrderDetail correctShipment(CorrectShipmentCommand command) {
		Order order = orderRepository.findForUpdate(command.orderId()).orElseThrow(OrderNotFoundException::new);
		Instant now = clock.instant();
		@Nullable Shipment current = order.getShipment();
		@Nullable String previousAudit = current == null ? null
				: current.getCarrier().name() + " " + current.getTrackingNumber();
		boolean changed;
		try {
			changed = order.correctShipment(command.by(), command.carrier(), command.trackingNumber(), now);
		}
		catch (OrderTransitionException ex) {
			throw new OrderStatusConflictException();
		}
		if (changed) {
			orderRepository.save(order);
			String currentAudit = command.carrier().name() + " " + command.trackingNumber().value();
			events.publishEvent(new OrderShipmentRecorded(order.getId(), previousAudit, currentAudit,
					command.by().id(), command.by().email(), now));
			emailSender.send(shipmentEmails.shipped(order));
		}
		return withCustomerMetadata(order, OrderDetail.ofWithCorrections(order));
	}

}
