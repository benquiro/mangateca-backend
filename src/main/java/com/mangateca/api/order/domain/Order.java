package com.mangateca.api.order.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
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
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Persistable;

/**
 * Agregado orden (data-model §1): líneas congeladas, historial de estados e intentos de pago. Toda transición pasa por
 * {@link OrderStatus#canTransitionTo}; si no se permite lanza {@link OrderTransitionException} sin modificar nada.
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

	@Column(nullable = false, precision = 12, scale = 0)
	private BigDecimal total;

	@Column(name = "total_quantity", nullable = false)
	private int totalQuantity;

	@Embedded
	private ShippingAddress shippingAddress;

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

	@OneToMany(mappedBy = "order", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
	@OrderBy("attemptedAt")
	@Getter(AccessLevel.NONE)
	private List<PaymentAttempt> paymentAttempts = new ArrayList<>();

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
	 * Orden nueva en {@code PENDING_PAYMENT} con las líneas en el orden recibido (posición 1, 2…), totales calculados,
	 * plazo de pago {@link #PAYMENT_WINDOW} y el primer cambio de estado. Sin líneas o con un producto repetido →
	 * {@link IllegalArgumentException}.
	 */
	public static Order place(UUID id, UUID customerId, String customerEmail, ShippingAddress shippingAddress,
			List<OrderLine> lines, Instant now) {
		if (lines.isEmpty()) {
			throw new IllegalArgumentException("la orden necesita al menos una línea");
		}
		Set<UUID> products = new HashSet<>();
		for (OrderLine line : lines) {
			if (!products.add(line.getProductId())) {
				throw new IllegalArgumentException("la orden no admite productos repetidos");
			}
		}
		Order order = new Order(id, customerId, customerEmail, shippingAddress, now);
		BigDecimal total = BigDecimal.ZERO;
		int totalQuantity = 0;
		int position = 1;
		for (OrderLine line : lines) {
			line.attach(order, position++);
			order.lines.add(line);
			total = total.add(line.getSubtotal());
			totalQuantity += line.getQuantity();
		}
		order.total = total;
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

	public void ship(Instant now) {
		transition(OrderStatus.SHIPPED, null, now);
	}

	public void deliver(Instant now) {
		transition(OrderStatus.DELIVERED, null, now);
	}

	/**
	 * Registra un intento de pago; solo en {@code PENDING_PAYMENT} (si no, {@link OrderTransitionException} sin
	 * registrarlo). Un intento {@code APPROVED} pasa la orden a {@code PAID} en la misma operación, por lo que nunca hay
	 * dos aprobados.
	 */
	public void recordPayment(PaymentAttempt attempt) {
		if (status != OrderStatus.PENDING_PAYMENT) {
			throw new OrderTransitionException();
		}
		attempt.attach(this);
		paymentAttempts.add(attempt);
		if (attempt.getResult() == PaymentAttemptResult.APPROVED) {
			markPaid(attempt.getAttemptedAt());
		}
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
		if (!status.canTransitionTo(target)) {
			throw new OrderTransitionException();
		}
		this.status = target;
		this.cancellationReason = reason;
		this.updatedAt = now;
		statusHistory.add(OrderStatusChange.of(this, statusHistory.size() + 1, target, reason, now));
	}

}
