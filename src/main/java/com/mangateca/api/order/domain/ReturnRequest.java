package com.mangateca.api.order.domain;

import com.mangateca.api.catalog.Money;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.Getter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

/**
 * Solicitud de devolución de líneas de una orden entregada (feature 034, US11, research R16). Todas las transiciones
 * viven aquí: {@code PENDING → ACCEPTED | REJECTED}, {@code ACCEPTED | REFUND_FAILED → REFUNDED | REFUND_FAILED} y
 * {@code REFUNDED} sin efecto al repetir la recepción. El importe es {@code Σ unitPrice × quantity} de sus líneas con el
 * precio congelado en la orden. Una transición no permitida lanza {@link ReturnTransitionException} sin modificar nada.
 */
@Entity
@Table(name = "return_requests")
@Getter
public class ReturnRequest {

	public static final int MAX_COMMENT_LENGTH = 1000;

	/** Longitud de la referencia de la pasarela, igual que la de {@link Refund}. */
	public static final int MAX_REFERENCE_LENGTH = Refund.MAX_REFERENCE_LENGTH;

	@Id
	private UUID id;

	@Column(name = "order_id", nullable = false, updatable = false)
	private UUID orderId;

	@Column(name = "customer_id", nullable = false, updatable = false)
	private UUID customerId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 24, updatable = false)
	private ReturnReason reason;

	@Column(name = "customer_comment", length = MAX_COMMENT_LENGTH, updatable = false)
	private @Nullable String customerComment;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private ReturnStatus status;

	@Column(name = "admin_comment", length = MAX_COMMENT_LENGTH)
	private @Nullable String adminComment;

	@Convert(converter = AbstractMoneyConverter.Positive.class)
	@Column(name = "refund_amount", nullable = false, updatable = false, precision = 12, scale = 0)
	private Money refundAmount;

	@Column(name = "refund_gateway_reference", length = MAX_REFERENCE_LENGTH)
	private @Nullable String refundGatewayReference;

	@JdbcTypeCode(SqlTypes.SMALLINT)
	@Column(name = "refund_failure_count", nullable = false)
	private int refundFailureCount;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "decided_at")
	private @Nullable Instant decidedAt;

	@Column(name = "decided_by_id")
	private @Nullable UUID decidedById;

	@Column(name = "decided_by", length = 254)
	private @Nullable String decidedBy;

	@Column(name = "received_at")
	private @Nullable Instant receivedAt;

	@Column(name = "refunded_at")
	private @Nullable Instant refundedAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	/** Nulo hasta el primer guardado: Spring Data decide con él si la entidad es nueva sin un {@code SELECT} previo. */
	@Version
	private @Nullable Long version;

	@ElementCollection(fetch = FetchType.LAZY)
	@CollectionTable(name = "return_request_lines", joinColumns = @JoinColumn(name = "return_request_id"))
	@Getter(lombok.AccessLevel.NONE)
	private List<ReturnRequestLine> lines = new ArrayList<>();

	protected ReturnRequest() {
		// JPA
	}

	private ReturnRequest(Order order, ReturnReason reason, @Nullable String comment, Money amount, Instant now) {
		this.id = UUID.randomUUID();
		this.orderId = order.getId();
		this.customerId = order.getCustomerId();
		this.reason = reason;
		this.customerComment = normalizeComment(comment);
		this.status = ReturnStatus.PENDING;
		this.refundAmount = amount;
		this.createdAt = now;
		this.updatedAt = now;
	}

	/**
	 * Solicitud nueva en {@code PENDING} por las unidades indicadas de las líneas de {@code order}
	 * ({@code orderLineId → cantidad}). La cantidad de cada línea debe estar entre 1 y la comprada, y las líneas deben
	 * ser de la orden; si no, o sin líneas, o con un comentario de más de {@value #MAX_COMMENT_LENGTH} caracteres →
	 * {@link IllegalArgumentException}. El comentario se recorta y vacío queda nulo.
	 */
	public static ReturnRequest request(Order order, ReturnReason reason, @Nullable String comment,
			Map<UUID, Integer> quantitiesByLine, Instant now) {
		if (quantitiesByLine.isEmpty()) {
			throw new IllegalArgumentException("la devolución necesita al menos una línea");
		}
		Map<UUID, OrderLine> orderLines = new HashMap<>();
		order.getLines().forEach(line -> orderLines.put(line.getId(), line));
		Money amount = Money.zero();
		for (Map.Entry<UUID, Integer> entry : quantitiesByLine.entrySet()) {
			OrderLine line = orderLines.get(entry.getKey());
			if (line == null) {
				throw new IllegalArgumentException("la línea no pertenece a la orden");
			}
			int quantity = entry.getValue();
			if (quantity < 1 || quantity > line.getQuantity()) {
				throw new IllegalArgumentException("la cantidad debe estar entre 1 y la comprada");
			}
			amount = amount.plus(line.getUnitPrice().times(quantity));
		}
		ReturnRequest request = new ReturnRequest(order, reason, comment, amount, now);
		quantitiesByLine.forEach((lineId, quantity) -> request.lines.add(new ReturnRequestLine(lineId, quantity)));
		return request;
	}

	public List<ReturnRequestLine> getLines() {
		return Collections.unmodifiableList(lines);
	}

	/** Unidades por línea de la orden. */
	public Map<UUID, Integer> quantitiesByOrderLine() {
		Map<UUID, Integer> quantities = new HashMap<>();
		lines.forEach(line -> quantities.put(line.getOrderLineId(), line.getQuantity()));
		return quantities;
	}

	/**
	 * Decisión del administrador, solo desde {@code PENDING}: aceptar deja la solicitud esperando la recepción; rechazar
	 * exige un comentario no vacío y libera las unidades. Fuera de {@code PENDING} → {@link ReturnTransitionException};
	 * rechazo sin comentario o con más de {@value #MAX_COMMENT_LENGTH} caracteres → {@link IllegalArgumentException}.
	 */
	public void decide(boolean accept, @Nullable String comment, Instant now) {
		decide(accept, comment, null, now);
	}

	public void decide(boolean accept, @Nullable String comment, @Nullable AdminActor by, Instant now) {
		if (status != ReturnStatus.PENDING) {
			throw new ReturnTransitionException();
		}
		@Nullable String normalized = normalizeComment(comment);
		if (!accept && normalized == null) {
			throw new IllegalArgumentException("rechazar una devolución exige un comentario");
		}
		this.status = accept ? ReturnStatus.ACCEPTED : ReturnStatus.REJECTED;
		this.adminComment = normalized;
		this.decidedAt = now;
		if (by != null) {
			this.decidedById = by.id();
			this.decidedBy = by.email();
		}
		this.updatedAt = now;
	}

	/** Indica si confirmar la recepción debe reembolsar: solo desde {@code ACCEPTED} o {@code REFUND_FAILED}. */
	public boolean awaitsRefund() {
		return status == ReturnStatus.ACCEPTED || status == ReturnStatus.REFUND_FAILED;
	}

	/**
	 * Reembolso confirmado por la pasarela, desde {@code ACCEPTED} o {@code REFUND_FAILED}. Desde {@code REFUNDED} no
	 * cambia nada y devuelve {@code false}; desde {@code PENDING} o {@code REJECTED} →
	 * {@link ReturnTransitionException}. Referencia en blanco o de más de {@value #MAX_REFERENCE_LENGTH} caracteres →
	 * {@link IllegalArgumentException}.
	 * @return {@code true} si cambió de estado
	 */
	public boolean markRefunded(String gatewayReference, Instant now) {
		if (status == ReturnStatus.REFUNDED) {
			return false;
		}
		if (!awaitsRefund()) {
			throw new ReturnTransitionException();
		}
		if (gatewayReference == null || gatewayReference.isBlank() || gatewayReference.length() > MAX_REFERENCE_LENGTH) {
			throw new IllegalArgumentException("la referencia del reembolso es obligatoria y tiene un máximo de 64 caracteres");
		}
		this.status = ReturnStatus.REFUNDED;
		this.refundGatewayReference = gatewayReference;
		if (this.receivedAt == null) {
			this.receivedAt = now;
		}
		this.refundedAt = now;
		this.updatedAt = now;
		return true;
	}

	/**
	 * La pasarela no pudo reembolsar: {@code ACCEPTED | REFUND_FAILED → REFUND_FAILED} con un fallo más. Desde otro
	 * estado → {@link ReturnTransitionException}.
	 */
	public void markRefundFailed(Instant now) {
		if (!awaitsRefund()) {
			throw new ReturnTransitionException();
		}
		this.status = ReturnStatus.REFUND_FAILED;
		this.refundFailureCount++;
		if (this.receivedAt == null) {
			this.receivedAt = now;
		}
		this.updatedAt = now;
	}

	/** Clave de idempotencia del reembolso: estable entre reintentos y confirmaciones concurrentes (FR-026b). */
	public String refundIdempotencyKey() {
		return UUID.nameUUIDFromBytes(("return-refund:" + id).getBytes(StandardCharsets.UTF_8)).toString();
	}

	private static @Nullable String normalizeComment(@Nullable String comment) {
		if (comment == null) {
			return null;
		}
		String stripped = comment.strip();
		if (stripped.isEmpty()) {
			return null;
		}
		if (stripped.length() > MAX_COMMENT_LENGTH) {
			throw new IllegalArgumentException("el comentario supera los " + MAX_COMMENT_LENGTH + " caracteres");
		}
		return stripped;
	}

}
