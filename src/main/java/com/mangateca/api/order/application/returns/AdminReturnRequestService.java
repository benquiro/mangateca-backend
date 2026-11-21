package com.mangateca.api.order.application.returns;

import com.mangateca.api.inventory.InventoryReturns;
import com.mangateca.api.mail.EmailSender;
import com.mangateca.api.order.ReturnStatusChangedByAdmin;
import com.mangateca.api.order.application.OrderNotFoundException;
import com.mangateca.api.order.application.payment.PaymentGateway;
import com.mangateca.api.order.application.payment.RefundRequest;
import com.mangateca.api.order.domain.AdminActor;
import com.mangateca.api.order.domain.Order;
import com.mangateca.api.order.domain.OrderLine;
import com.mangateca.api.order.domain.OrderRepository;
import com.mangateca.api.order.domain.PaymentAttempt;
import com.mangateca.api.catalog.Money;
import com.mangateca.api.order.domain.ReturnRequest;
import com.mangateca.api.order.domain.ReturnRequestRepository;
import com.mangateca.api.order.domain.ReturnStatus;
import com.mangateca.api.order.domain.ReturnTransitionException;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Gestión de solicitudes de devolución por el administrador (feature 034, US11, FR-026 a FR-026c). La confirmación de
 * la recepción sigue el orden de {@code AdminOrderService}: TX1 comprueba y prepara el reembolso, la llamada a la
 * pasarela corre fuera de toda transacción y TX2 cierra de forma idempotente bajo el bloqueo de la solicitud y de la
 * orden. El reembolso usa una clave estable por solicitud, así que reintentos y confirmaciones concurrentes nunca
 * reembolsan ni reponen stock dos veces; el stock se repone solo en la transición a {@code REFUNDED}.
 */
@Service
@PreAuthorize("hasRole('ADMIN')")
public class AdminReturnRequestService {

	private static final Logger log = LoggerFactory.getLogger(AdminReturnRequestService.class);

	private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt", "id");

	private final ReturnRequestRepository returnRequestRepository;

	private final OrderRepository orderRepository;

	private final PaymentGateway paymentGateway;

	private final InventoryReturns inventoryReturns;

	private final ReturnRequestViews views;

	private final Clock clock;

	private final ApplicationEventPublisher events;

	private final TransactionTemplate transaction;

	private final EmailSender emailSender;

	private final ReturnEmails emails;

	public AdminReturnRequestService(ReturnRequestRepository returnRequestRepository, OrderRepository orderRepository,
			PaymentGateway paymentGateway, InventoryReturns inventoryReturns, ReturnRequestViews views, Clock clock,
			PlatformTransactionManager transactionManager, ApplicationEventPublisher events, EmailSender emailSender,
			ReturnEmails emails) {
		this.emailSender = emailSender;
		this.emails = emails;
		this.returnRequestRepository = returnRequestRepository;
		this.orderRepository = orderRepository;
		this.paymentGateway = paymentGateway;
		this.inventoryReturns = inventoryReturns;
		this.views = views;
		this.clock = clock;
		this.events = events;
		this.transaction = new TransactionTemplate(transactionManager);
	}

	/** Solicitudes de todos los clientes, de la más reciente a la más antigua, opcionalmente por estado: 3 consultas. */
	@Transactional(readOnly = true)
	public Page<ReturnRequestView> list(@Nullable ReturnStatus status, int page, int size) {
		PageRequest pageable = PageRequest.of(page, size, NEWEST_FIRST);
		Page<ReturnRequest> found = status == null ? returnRequestRepository.findAll(pageable)
				: returnRequestRepository.findByStatus(status, pageable);
		if (found.isEmpty()) {
			return new PageImpl<>(List.of(), pageable, found.getTotalElements());
		}
		List<UUID> ids = found.getContent().stream().map(ReturnRequest::getId).toList();
		List<ReturnRequest> withLines = returnRequestRepository.findAllByIdWithLines(ids);
		return new PageImpl<>(views.of(withLines), pageable, found.getTotalElements());
	}

	/**
	 * Detalle de una solicitud.
	 * @throws OrderNotFoundException si no existe (mismo 404 que el resto de recursos)
	 */
	@Transactional(readOnly = true)
	public ReturnRequestView get(UUID id) {
		return returnRequestRepository.findByIdWithLines(id)
			.map(views::of)
			.orElseThrow(OrderNotFoundException::new);
	}

	/**
	 * Acepta (queda esperando la recepción) o rechaza (con comentario obligatorio, libera las unidades) una solicitud
	 * {@code PENDING}.
	 * @throws OrderNotFoundException si no existe
	 * @throws InvalidReturnRequestException si el destino no es {@code ACCEPTED} ni {@code REJECTED} o falta el
	 * comentario de un rechazo
	 * @throws ReturnRequestStateException si la solicitud no está {@code PENDING}
	 */
	@Transactional
	public ReturnRequestView decide(UUID id, ReturnStatus target, @Nullable String comment) {
		return decide(id, target, comment, null);
	}

	@Transactional
	public ReturnRequestView decide(UUID id, ReturnStatus target, @Nullable String comment, @Nullable AdminActor by) {
		if (target != ReturnStatus.ACCEPTED && target != ReturnStatus.REJECTED) {
			throw new InvalidReturnRequestException(
					List.of(new InvalidReturnRequestException.FieldError("status", "Solo se admite ACCEPTED o REJECTED.")));
		}
		ReturnRequest request = returnRequestRepository.findForUpdate(id).orElseThrow(OrderNotFoundException::new);
		ReturnStatus previous = request.getStatus();
		if (previous != ReturnStatus.PENDING) {
			throw new ReturnRequestStateException();
		}
		if (target == ReturnStatus.REJECTED && (comment == null || comment.isBlank())) {
			throw new InvalidReturnRequestException(List
				.of(new InvalidReturnRequestException.FieldError("comment", "El rechazo exige un comentario.")));
		}
		Instant now = clock.instant();
		request.decide(target == ReturnStatus.ACCEPTED, comment, by, now);
		Order order = orderRepository.findById(request.getOrderId())
			.orElseThrow(() -> new IllegalStateException("la solicitud de devolución no tiene orden"));
		// Tras confirmar la transacción; un fallo de entrega no cambia la respuesta ni deshace la decisión.
		emailSender.send(target == ReturnStatus.ACCEPTED ? emails.accepted(order, request)
				: emails.rejected(order, request));
		if (by != null) {
			events.publishEvent(new ReturnStatusChangedByAdmin(request.getId(), request.getOrderId(), previous.name(),
					request.getStatus().name(), request.getAdminComment(), null, by.id(), by.email(), now));
		}
		return views.of(request);
	}

	/**
	 * Confirma que el producto llegó: reembolsa por la pasarela y, solo si responde, marca {@code REFUNDED} y repone el
	 * stock con un movimiento {@code RETURN}. Repetirla sobre una solicitud {@code REFUNDED} no hace nada; sobre una
	 * {@code REFUND_FAILED} reintenta el reembolso con la misma clave.
	 * @throws OrderNotFoundException si no existe
	 * @throws ReturnRequestStateException si la solicitud está {@code PENDING} o {@code REJECTED}
	 * @throws ReturnRefundFailedException si la pasarela falla (la solicitud queda {@code REFUND_FAILED}, sin stock)
	 */
	public ReturnRequestView confirmReceipt(UUID id) {
		return confirmReceipt(id, null);
	}

	public ReturnRequestView confirmReceipt(UUID id, @Nullable AdminActor by) {
		ReceiptPreparation preparation = Objects.requireNonNull(transaction.execute(status -> prepareReceipt(id)));
		return switch (preparation) {
			case ReceiptPreparation.AlreadyRefunded(ReturnRequestView view) -> view;
			case ReceiptPreparation.NeedsRefund(RefundRequest refundRequest) -> refund(id, refundRequest, by);
		};
	}

	private ReturnRequestView refund(UUID id, RefundRequest refundRequest, @Nullable AdminActor by) {
		String gatewayReference;
		try {
			gatewayReference = paymentGateway.refund(refundRequest);
		}
		catch (RuntimeException ex) {
			log.warn("El reembolso de la devolución {} falló: {}", id, ex.getClass().getSimpleName());
			@Nullable ReturnRequestView concurrent = transaction.execute(status -> recordRefundFailure(id));
			if (concurrent != null) {
				return concurrent;
			}
			throw new ReturnRefundFailedException();
		}
		return Objects.requireNonNull(transaction.execute(status -> finalizeRefund(id, gatewayReference, by)));
	}

	private ReceiptPreparation prepareReceipt(UUID id) {
		ReturnRequest request = returnRequestRepository.findForUpdate(id).orElseThrow(OrderNotFoundException::new);
		if (request.getStatus() == ReturnStatus.REFUNDED) {
			return new ReceiptPreparation.AlreadyRefunded(views.of(request));
		}
		if (!request.awaitsRefund()) {
			throw new ReturnRequestStateException();
		}
		Order order = orderRepository.findById(request.getOrderId())
			.orElseThrow(() -> new IllegalStateException("la solicitud de devolución no tiene orden"));
		PaymentAttempt approved = order.approvedPayment()
			.orElseThrow(() -> new IllegalStateException("orden entregada sin pago aprobado"));
		return new ReceiptPreparation.NeedsRefund(new RefundRequest(order.getId(), approved.getGatewayReference(),
				request.getRefundAmount(), request.refundIdempotencyKey()));
	}

	private ReturnRequestView finalizeRefund(UUID id, String gatewayReference, @Nullable AdminActor by) {
		ReturnRequest request = returnRequestRepository.findForUpdate(id).orElseThrow(OrderNotFoundException::new);
		if (request.getStatus() == ReturnStatus.REFUNDED) {
			return views.of(request);
		}
		ReturnStatus previous = request.getStatus();
		Order order = orderRepository.findForUpdate(request.getOrderId())
			.orElseThrow(() -> new IllegalStateException("la solicitud de devolución no tiene orden"));
		Money alreadyRefunded = Money.zero();
		for (ReturnRequest other : returnRequestRepository.findByOrderIdWithLines(order.getId())) {
			if (other.getStatus() == ReturnStatus.REFUNDED) {
				alreadyRefunded = alreadyRefunded.plus(other.getRefundAmount());
			}
		}
		order.requireReturnRefundWithinTotal(alreadyRefunded, request.getRefundAmount());
		Instant now = clock.instant();
		try {
			request.markRefunded(gatewayReference, now);
		}
		catch (ReturnTransitionException ex) {
			throw new ReturnRequestStateException();
		}
		if (by != null) {
			events.publishEvent(new ReturnStatusChangedByAdmin(request.getId(), request.getOrderId(), previous.name(),
					request.getStatus().name(), request.getAdminComment(), gatewayReference, by.id(), by.email(), now));
		}
		Map<UUID, OrderLine> orderLines = new HashMap<>();
		order.getLines().forEach(line -> orderLines.put(line.getId(), line));
		Map<UUID, Integer> byProduct = new HashMap<>();
		request.quantitiesByOrderLine()
			.forEach((lineId, quantity) -> byProduct.merge(orderLines.get(lineId).getProductId(), quantity,
					Integer::sum));
		inventoryReturns.restock(order.getId(), byProduct);
		emailSender.send(emails.refunded(order, request));
		return views.of(request);
	}

	/** Devuelve la vista si otra confirmación ya reembolsó la solicitud; si no, registra el fallo y devuelve nulo. */
	private @Nullable ReturnRequestView recordRefundFailure(UUID id) {
		ReturnRequest request = returnRequestRepository.findForUpdate(id).orElseThrow(OrderNotFoundException::new);
		if (request.getStatus() == ReturnStatus.REFUNDED) {
			return views.of(request);
		}
		Instant now = clock.instant();
		try {
			request.markRefundFailed(now);
		}
		catch (ReturnTransitionException ex) {
			throw new ReturnRequestStateException();
		}
		return null;
	}

	private sealed interface ReceiptPreparation {

		record AlreadyRefunded(ReturnRequestView view) implements ReceiptPreparation {
		}

		record NeedsRefund(RefundRequest refundRequest) implements ReceiptPreparation {
		}

	}

}
