package com.mangateca.api.inventory.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Persistable;

/**
 * Movimiento de stock inmutable: se crea solo desde {@link StockLevel#adjust} (ajuste del administrador),
 * {@link StockLevel#reserve} y {@link StockLevel#release} (orden, sin administrador) y nunca se modifica.
 */
@Entity
@Table(name = "stock_movements")
@Getter
public class StockMovement implements Persistable<UUID> {

	/** Longitud máxima de la nota tras recortar los espacios externos. */
	public static final int MAX_NOTE_LENGTH = 500;

	@Id
	private UUID id;

	@Column(name = "product_id", nullable = false)
	private UUID productId;

	@Column(nullable = false)
	private int delta;

	@Column(name = "quantity_after", nullable = false)
	private int quantityAfter;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 10)
	private MovementReason reason;

	@Column(length = MAX_NOTE_LENGTH)
	private @Nullable String note;

	/** Nulo en movimientos {@code ORDER} y {@code RELEASE}. */
	@Column(name = "admin_id")
	private @Nullable UUID adminId;

	/** Nulo en movimientos {@code ORDER} y {@code RELEASE}. */
	@Column(name = "admin_email", length = 254)
	private @Nullable String adminEmail;

	/** Orden que causó el movimiento; nulo en ajustes del administrador. */
	@Column(name = "order_id")
	private @Nullable UUID orderId;

	/** Versión que tiene el stock tras este ajuste; ordena el historial (research R7). */
	@Column(name = "stock_version", nullable = false)
	private long stockVersion;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	/** Verdadero hasta que se inserta o se carga: evita el {@code SELECT} previo de {@code merge} con id asignado. */
	@Transient
	@Getter(AccessLevel.NONE)
	private boolean newMovement = true;

	protected StockMovement() {
		// JPA
	}

	private StockMovement(UUID productId, int delta, int quantityAfter, MovementReason reason,
			@Nullable String note, @Nullable AdminRef by, @Nullable UUID orderId, Instant createdAt,
			long stockVersion) {
		this.id = UUID.randomUUID();
		this.productId = productId;
		this.delta = delta;
		this.quantityAfter = quantityAfter;
		this.reason = reason;
		this.note = note;
		this.adminId = by == null ? null : by.id();
		this.adminEmail = by == null ? null : by.email();
		this.orderId = orderId;
		this.stockVersion = stockVersion;
		this.createdAt = createdAt;
	}

	@Override
	public boolean isNew() {
		return newMovement;
	}

	@PostPersist
	@PostLoad
	void markNotNew() {
		this.newMovement = false;
	}

	/** Movimiento del ajuste ya aplicado a {@code stock}: la cantidad resultante es la actual del stock. */
	static StockMovement record(StockLevel stock, int delta, AdjustmentReason reason, @Nullable String note,
			AdminRef by, Instant at, long stockVersion) {
		return new StockMovement(stock.getProductId(), delta, stock.getQuantity(), MovementReason.of(reason),
				normalizeNote(note), by, null, at, stockVersion);
	}

	/**
	 * Movimiento de una reserva ({@code ORDER}), liberación ({@code RELEASE}) o reposición por devolución
	 * ({@code RETURN}) ya aplicada a {@code stock}, sin administrador. Otro motivo → {@link IllegalArgumentException}.
	 */
	static StockMovement forOrder(StockLevel stock, int delta, MovementReason reason, UUID orderId, Instant at,
			long stockVersion) {
		if (reason != MovementReason.ORDER && reason != MovementReason.RELEASE && reason != MovementReason.RETURN) {
			throw new IllegalArgumentException("motivo no válido para un movimiento de orden");
		}
		return new StockMovement(stock.getProductId(), delta, stock.getQuantity(), reason, null, null, orderId, at,
				stockVersion);
	}

	/**
	 * Indica si este movimiento repone un producto agotado: sube el stock ({@code delta > 0}) y la cantidad anterior
	 * era 0 (FR-009). Cubre ajustes del administrador y liberaciones de órdenes; una reserva nunca repone.
	 */
	public boolean replenished() {
		return delta > 0 && quantityAfter - delta == 0;
	}

	/**
	 * Recorta los espacios externos; una nota vacía queda nula. Más de {@link #MAX_NOTE_LENGTH} caracteres tras
	 * recortar → {@link IllegalArgumentException}.
	 */
	public static @Nullable String normalizeNote(@Nullable String note) {
		if (note == null) {
			return null;
		}
		String stripped = note.strip();
		if (stripped.isEmpty()) {
			return null;
		}
		if (stripped.length() > MAX_NOTE_LENGTH) {
			throw new IllegalArgumentException("la nota supera los " + MAX_NOTE_LENGTH + " caracteres");
		}
		return stripped;
	}

}
