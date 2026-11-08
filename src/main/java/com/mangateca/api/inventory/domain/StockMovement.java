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

/** Movimiento de stock inmutable: se crea solo desde {@link StockLevel#adjust} y nunca se modifica. */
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
	private AdjustmentReason reason;

	@Column(length = MAX_NOTE_LENGTH)
	private @Nullable String note;

	@Column(name = "admin_id", nullable = false)
	private UUID adminId;

	@Column(name = "admin_email", nullable = false, length = 254)
	private String adminEmail;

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

	private StockMovement(UUID productId, int delta, int quantityAfter, AdjustmentReason reason,
			@Nullable String note, AdminRef by, Instant createdAt, long stockVersion) {
		this.id = UUID.randomUUID();
		this.productId = productId;
		this.delta = delta;
		this.quantityAfter = quantityAfter;
		this.reason = reason;
		this.note = note;
		this.adminId = by.id();
		this.adminEmail = by.email();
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
		return new StockMovement(stock.getProductId(), delta, stock.getQuantity(), reason, normalizeNote(note), by, at,
				stockVersion);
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
