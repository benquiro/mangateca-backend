package com.mangateca.api.order.domain;

import com.mangateca.api.catalog.Money;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Persistable;

/**
 * Agregado orden (data-model §1): líneas congeladas, historial de estados, intentos de pago y, si un administrador
 * canceló una orden pagada, su reembolso. Toda transición del cliente, del sistema y del despacho pasa por
 * {@link OrderStatus#canTransitionTo}; la cancelación administrativa tiene sus propias reglas
 * ({@link #cancelByAdmin}). Si una transición no se permite lanza {@link OrderTransitionException} sin modificar nada.
 * {@code Order} es palabra reservada en JPQL: la entidad se llama {@code CustomerOrder} (research R12).
 */
@Entity(name = "CustomerOrder")
@Table(name = "orders")
@Getter
public class Order implements Persistable<UUID> {

	/** Plazo para pagar una orden desde su creación (FR-014). */
	public static final Duration PAYMENT_WINDOW = Duration.ofMinutes(30);

	@Id
	private UUID id;

	@Column(name = "customer_id", nullable = false)
	private UUID customerId;

	@Column(name = "customer_email", nullable = false, length = 254)
	private String customerEmail;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private OrderStatus status;

	/** Presente solo en {@code CANCELLED}. */
	@Enumerated(EnumType.STRING)
	@Column(name = "cancellation_reason", length = 10)
	private @Nullable CancellationReason cancellationReason;

	@Convert(converter = AbstractMoneyConverter.Positive.class)
	@Column(nullable = false, precision = 12, scale = 0)
	private Money total;

	@Convert(converter = AbstractMoneyConverter.NonNegative.class)
	@Column(name = "shipping_cost", nullable = false, precision = 12, scale = 0)
	private Money shippingCost;

	@Convert(converter = AbstractMoneyConverter.NonNegative.class)
	@Column(name = "products_subtotal", nullable = false, insertable = false, updatable = false,
			precision = 12, scale = 0)
	private Money productsSubtotal;

	@Column(name = "total_quantity", nullable = false)
	private int totalQuantity;

	@Embedded
	private ShippingAddress shippingAddress;

	@Embedded
	private @Nullable Shipment shipment;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "payment_deadline", nullable = false)
	private Instant paymentDeadline;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@OneToMany(mappedBy = "order", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
	@OrderBy("position")
	@Getter(AccessLevel.NONE)
	private List<OrderLine> lines = new ArrayList<>();

	@OneToMany(mappedBy = "order", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
	@OrderBy("sequence")
	@Getter(AccessLevel.NONE)
	private List<OrderStatusChange> statusHistory = new ArrayList<>();

	@OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
	@OrderBy("attemptedAt")
	@Getter(AccessLevel.NONE)
	private List<PaymentAttempt> paymentAttempts = new ArrayList<>();

	/** Como máximo un reembolso (data-model §1); colección perezosa para evitar N+1 en los listados (research R5). */
	@OneToMany(mappedBy = "order", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
	@Getter(AccessLevel.NONE)
	private List<Refund> refunds = new ArrayList<>();

	@OneToMany(mappedBy = "order", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
	@OrderBy("sequence")
	@Getter(AccessLevel.NONE)
	private List<ShipmentCorrection> shipmentCorrections = new ArrayList<>();

	/** Verdadero hasta que se inserta o se carga: evita el {@code SELECT} previo de {@code merge} con id asignado. */
	@Transient
	@Getter(AccessLevel.NONE)
	private boolean newOrder = true;

	protected Order() {
		// JPA
	}

	private Order(UUID id, UUID customerId, String customerEmail, ShippingAddress shippingAddress, Instant now) {
		this.id = id;
		this.customerId = customerId;
		this.customerEmail = customerEmail;
		this.shippingAddress = shippingAddress;
		this.status = OrderStatus.PENDING_PAYMENT;
		this.createdAt = now;
		this.updatedAt = now;
		this.paymentDeadline = now.plus(PAYMENT_WINDOW);
	}

	/**
	 * Orden nueva en {@code PENDING_PAYMENT} con las líneas en el orden recibido (posición 1, 2…), totales calculados
	 * incluyendo el costo de envío, plazo de pago {@link #PAYMENT_WINDOW} y el primer cambio de estado. Sin líneas, con
	 * un producto repetido o con envío negativo/con decimales → {@link IllegalArgumentException}.
	 */
	public static Order place(UUID id, UUID customerId, String customerEmail, ShippingAddress shippingAddress,
			List<OrderLine> lines, Money shippingCost, Instant now) {
		if (lines.isEmpty()) {
			throw new IllegalArgumentException("la orden necesita al menos una línea");
		}
		if (shippingCost == null) {
			throw new IllegalArgumentException("el costo de envío debe ser un entero CLP mayor o igual a 0");
		}
		Set<UUID> products = new HashSet<>();
		for (OrderLine line : lines) {
			if (!products.add(line.getProductId())) {
				throw new IllegalArgumentException("la orden no admite productos repetidos");
			}
		}
		Order order = new Order(id, customerId, customerEmail, shippingAddress, now);
		Money subtotal = Money.zero();
		int totalQuantity = 0;
		int position = 1;
		for (OrderLine line : lines) {
			line.attach(order, position++);
			order.lines.add(line);
			subtotal = subtotal.plus(line.getSubtotal());
			totalQuantity += line.getQuantity();
		}
		order.productsSubtotal = subtotal;
		order.shippingCost = shippingCost;
		order.total = subtotal.plus(shippingCost);
		order.totalQuantity = totalQuantity;
		order.statusHistory.add(OrderStatusChange.of(order, 1, OrderStatus.PENDING_PAYMENT, null, now));
		return order;
	}

	public List<OrderLine> getLines() {
		return Collections.unmodifiableList(lines);
	}

	public List<OrderStatusChange> getStatusHistory() {
		return Collections.unmodifiableList(statusHistory);
	}

	public List<PaymentAttempt> getPaymentAttempts() {
		return Collections.unmodifiableList(paymentAttempts);
	}

	public List<ShipmentCorrection> getShipmentCorrections() {
		return Collections.unmodifiableList(shipmentCorrections);
	}

	/** Reembolso de la orden, si un administrador la canceló estando pagada. */
	public Optional<Refund> getRefund() {
		return refunds.stream().findFirst();
	}

	/** Instante de la entrega: el último cambio a {@code DELIVERED} del historial; vacío si la orden no se entregó. */
	public Optional<Instant> deliveredAt() {
		return statusHistory.stream()
			.filter(change -> change.getStatus() == OrderStatus.DELIVERED)
			.map(OrderStatusChange::getChangedAt)
			.max(Comparator.naturalOrder());
	}

	/**
	 * Tope de las devoluciones (FR-026c): lo ya reembolsado por devoluciones más el importe nuevo no puede superar el
	 * total pagado. Superarlo es un dato inconsistente (las unidades y el precio están acotados por la orden) →
	 * {@link IllegalStateException} sin modificar nada.
	 */
	public void requireReturnRefundWithinTotal(Money alreadyRefunded, Money newAmount) {
		if (alreadyRefunded.plus(newAmount).compareTo(total) > 0) {
			throw new IllegalStateException("la suma reembolsada por devoluciones supera el total pagado de la orden");
		}
	}

	/** Intento de pago aprobado (como máximo uno). */
	public Optional<PaymentAttempt> approvedPayment() {
		return paymentAttempts.stream().filter(a -> a.getResult() == PaymentAttemptResult.APPROVED).findFirst();
	}

	/** Intento de pago pendiente en curso (como máximo uno). */
	public Optional<PaymentAttempt> pendingPayment() {
		return paymentAttempts.stream().filter(a -> a.getResult() == PaymentAttemptResult.PENDING).findFirst();
	}

	/** Intento activo ({@code REQUESTED} o {@code PENDING}), como máximo uno por orden. */
	public Optional<PaymentAttempt> activePayment() {
		return paymentAttempts.stream()
			.filter(a -> a.getResult() == PaymentAttemptResult.REQUESTED || a.getResult() == PaymentAttemptResult.PENDING)
			.findFirst();
	}

	/** Intento previamente registrado para una clave idempotente de pasarela ({@code gateway_idempotency_key}). */
	public Optional<PaymentAttempt> attemptByGatewayIdempotencyKey(String key) {
		if (key == null) {
			return Optional.empty();
		}
		return paymentAttempts.stream().filter(a -> key.equals(a.getGatewayIdempotencyKey())).findFirst();
	}

	/** Verdadero si la orden sigue pendiente de pago y {@code now} alcanzó el plazo. */
	public boolean isPaymentOverdue(Instant now) {
		return status == OrderStatus.PENDING_PAYMENT && !now.isBefore(paymentDeadline);
	}

	public void markPaid(Instant now) {
		transition(OrderStatus.PAID, null, now);
	}

	public void cancel(CancellationReason reason, Instant now) {
		transition(OrderStatus.CANCELLED, reason, now);
	}

	/** {@code PAID → SHIPPED} por un administrador, con transportista y guía obligatorios y nota opcional (FR-009, FR-012). */
	public void ship(AdminActor by, Shipment shipment, @Nullable StatusNote note, Instant now) {
		if (shipment == null) {
			throw new IllegalArgumentException("el despacho es obligatorio");
		}
		transition(OrderStatus.SHIPPED, null, now, by, note);
		this.shipment = shipment;
	}

	/**
	 * Corrige transportista o número de guía de una orden {@code SHIPPED} (FR-022..FR-025). Devuelve {@code false} sin
	 * registrar cambios si coinciden con los vigentes. Si la orden fue despachada antes de la feature 029 (sin despacho),
	 * registra valores anteriores nulos y toma {@code shippedAt} del cambio a {@code SHIPPED} en el historial.
	 */
	public boolean correctShipment(AdminActor by, Carrier carrier, TrackingNumber tracking, Instant now) {
		if (status != OrderStatus.SHIPPED) {
			throw new OrderTransitionException();
		}
		if (this.shipment != null
				&& this.shipment.getCarrier() == carrier
				&& this.shipment.getTrackingNumber().equals(tracking.value())) {
			return false;
		}
		@Nullable Carrier previousCarrier = this.shipment == null ? null : this.shipment.getCarrier();
		@Nullable String previousTracking = this.shipment == null ? null : this.shipment.getTrackingNumber();
		Instant shippedAt = this.shipment != null ? this.shipment.getShippedAt() : shippedAtFromHistory(now);
		this.shipment = Shipment.of(carrier, tracking, shippedAt);
		this.updatedAt = now;
		int sequence = shipmentCorrections.size() + 1;
		shipmentCorrections.add(ShipmentCorrection.of(this, sequence, by, previousCarrier, previousTracking, carrier,
				tracking, now));
		return true;
	}

	private Instant shippedAtFromHistory(Instant fallback) {
		return statusHistory.stream()
			.filter(change -> change.getStatus() == OrderStatus.SHIPPED)
			.map(OrderStatusChange::getChangedAt)
			.findFirst()
			.orElse(fallback);
	}

	/** {@code SHIPPED → DELIVERED} por un administrador, con nota opcional (FR-011). */
	public void deliver(AdminActor by, @Nullable StatusNote note, Instant now) {
		transition(OrderStatus.DELIVERED, null, now, by, note);
	}

	/**
	 * Cancelación por un administrador (data-model §1, research R2): motivo {@code ADMIN} y un cambio de estado con el
	 * autor y la nota. Desde {@code PENDING_PAYMENT} {@code refundReference} MUST ser nula; desde {@code PAID} MUST
	 * estar presente y crea el reembolso por el total asociado al pago aprobado. Si no, {@link IllegalArgumentException};
	 * en cualquier otro estado, {@link OrderTransitionException}. En ambos casos sin modificar nada.
	 */
	public void cancelByAdmin(AdminActor by, StatusNote note, @Nullable String refundReference, Instant now) {
		@Nullable Refund refund = switch (status) {
			case PENDING_PAYMENT -> {
				if (refundReference != null) {
					throw new IllegalArgumentException("una orden pendiente no se reembolsa");
				}
				yield null;
			}
			case PAID -> {
				if (refundReference == null) {
					throw new IllegalArgumentException("una orden pagada exige el reembolso");
				}
				PaymentAttempt approved = approvedPayment()
					.orElseThrow(() -> new IllegalStateException("orden pagada sin pago aprobado"));
				yield Refund.of(this, approved, total, refundReference, RefundReason.ADMIN_CANCELLATION, now);
			}
			case SHIPPED, DELIVERED, CANCELLED -> throw new OrderTransitionException();
		};
		if (refund != null) {
			refunds.add(refund);
		}
		apply(OrderStatus.CANCELLED, CancellationReason.ADMIN, now, by, note);
	}

	/**
	 * Registra un intento de pago {@code PENDING} en {@code PENDING_PAYMENT} sin otro intento pendiente (si no,
	 * {@link OrderTransitionException} sin registrarlo).
	 */
	public void startPayment(PaymentAttempt pending) {
		if (status != OrderStatus.PENDING_PAYMENT || activePayment().isPresent()) {
			throw new OrderTransitionException();
		}
		if (pending.getResult() != PaymentAttemptResult.PENDING) {
			throw new IllegalArgumentException("el intento inicial debe estar PENDING");
		}
		pending.attach(this);
		paymentAttempts.add(pending);
	}

	/** Reserva un intento {@code REQUESTED} antes de invocar la pasarela fuera de bloqueo en BD (H09). */
	public void requestPayment(PaymentAttempt requested) {
		if (status != OrderStatus.PENDING_PAYMENT || activePayment().isPresent()) {
			throw new OrderTransitionException();
		}
		if (requested.getResult() != PaymentAttemptResult.REQUESTED) {
			throw new IllegalArgumentException("el intento reservado debe estar REQUESTED");
		}
		requested.attach(this);
		paymentAttempts.add(requested);
	}

	/** Promueve un intento {@code REQUESTED} a {@code PENDING} una vez aceptado el cobro por la pasarela (H09). */
	public void completeRequestedPayment(UUID attemptId, String gatewayReference) {
		PaymentAttempt attempt = paymentAttempts.stream()
			.filter(a -> a.getId().equals(attemptId))
			.findFirst()
			.orElseThrow(() -> new IllegalStateException("intento de pago reservado inexistente: " + attemptId));
		attempt.markPending(gatewayReference);
	}

	/** Elimina un intento solo si sigue en estado {@code REQUESTED} (aborto tras fallo de pasarela o recuperación). */
	public boolean removeRequestedAttempt(UUID attemptId) {
		return paymentAttempts
			.removeIf(a -> a.getId().equals(attemptId) && a.getResult() == PaymentAttemptResult.REQUESTED);
	}

	/** Descarta cualquier intento {@code REQUESTED} sin referencia externa al expirar la orden. */
	public boolean clearRequestedAttempts() {
		return paymentAttempts.removeIf(a -> a.getResult() == PaymentAttemptResult.REQUESTED);
	}

	/**
	 * Aprueba el intento pendiente {@code paymentId} y pasa la orden a {@code PAID} en la misma operación (FR-004).
	 */
	public void approvePayment(String paymentId, Instant now) {
		PaymentAttempt attempt = requireAttempt(paymentId);
		if (attempt.getResult() != PaymentAttemptResult.PENDING) {
			throw new PaymentAttemptTransitionException();
		}
		if (status != OrderStatus.PENDING_PAYMENT) {
			throw new OrderTransitionException();
		}
		attempt.approve(now);
		markPaid(now);
	}

	/**
	 * Rechaza el intento pendiente {@code paymentId} sin cambiar el estado de la orden (FR-003).
	 */
	public void declinePayment(String paymentId, Instant now) {
		PaymentAttempt attempt = requireAttempt(paymentId);
		if (attempt.getResult() != PaymentAttemptResult.PENDING) {
			throw new PaymentAttemptTransitionException();
		}
		attempt.decline(now);
	}

	/**
	 * Aprobación tardía sobre una orden {@code CANCELLED}: aprueba el intento pendiente, crea el reembolso
	 * {@link RefundReason#LATE_APPROVAL} por el total y deja el estado de la orden sin cambios (FR-009).
	 */
	public void approveLatePayment(String paymentId, String refundReference, Instant now) {
		PaymentAttempt attempt = requireAttempt(paymentId);
		if (attempt.getResult() != PaymentAttemptResult.PENDING) {
			throw new PaymentAttemptTransitionException();
		}
		if (status != OrderStatus.CANCELLED) {
			throw new OrderTransitionException();
		}
		Refund refund = Refund.of(this, attempt, total, refundReference, RefundReason.LATE_APPROVAL, now);
		attempt.approve(now);
		refunds.add(refund);
	}

	private PaymentAttempt requireAttempt(String paymentId) {
		return paymentAttempts.stream()
			.filter(a -> paymentId.equals(a.getGatewayReference()))
			.findFirst()
			.orElseThrow(() -> new IllegalArgumentException("intento de pago inexistente: " + paymentId));
	}

	/** Unidades por producto, en el orden de las líneas. */
	public Map<UUID, Integer> quantitiesByProduct() {
		Map<UUID, Integer> quantities = new LinkedHashMap<>();
		for (OrderLine line : lines) {
			quantities.put(line.getProductId(), line.getQuantity());
		}
		return Collections.unmodifiableMap(quantities);
	}

	@Override
	public boolean isNew() {
		return newOrder;
	}

	@PostPersist
	@PostLoad
	void markNotNew() {
		this.newOrder = false;
	}

	private void transition(OrderStatus target, @Nullable CancellationReason reason, Instant now) {
		transition(target, reason, now, null, null);
	}

	private void transition(OrderStatus target, @Nullable CancellationReason reason, Instant now,
			@Nullable AdminActor by, @Nullable StatusNote note) {
		if (!status.canTransitionTo(target)) {
			throw new OrderTransitionException();
		}
		apply(target, reason, now, by, note);
	}

	private void apply(OrderStatus target, @Nullable CancellationReason reason, Instant now, @Nullable AdminActor by,
			@Nullable StatusNote note) {
		this.status = target;
		this.cancellationReason = reason;
		this.updatedAt = now;
		int sequence = statusHistory.size() + 1;
		statusHistory.add(by == null ? OrderStatusChange.of(this, sequence, target, reason, now)
				: OrderStatusChange.byAdmin(this, sequence, target, reason, now, by, note));
	}

}
