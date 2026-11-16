package com.mangateca.api.inventory.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import org.jspecify.annotations.Nullable;

/** Stock de un producto: una fila por producto, con bloqueo optimista propio (independiente del producto). */
@Entity
@Table(name = "stock_levels")
@Getter
public class StockLevel {

	/** Límite absoluto de un ajuste (Clarify 4). */
	public static final int MAX_ADJUSTMENT = 100_000;

	@Id
	@Column(name = "product_id")
	private UUID productId;

	/** Unidades disponibles; mayor o igual que 0 siempre. */
	@Column(nullable = false)
	private int quantity;

	/** Nunca nulo en filas cargadas. */
	@Version
	@Column(nullable = false)
	private Long version;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected StockLevel() {
		// JPA
	}

	private StockLevel(UUID productId, int quantity, long version, Instant updatedAt) {
		this.productId = productId;
		this.quantity = quantity;
		this.version = version;
		this.updatedAt = updatedAt;
	}

	/**
	 * Stock recién creado: cantidad 0 y versión 0. En producción la fila nace por {@code insertIfAbsent} (SQL idempotente,
	 * research R3); esta fábrica, de paquete, es la única forma de construir un stock en memoria para los tests de dominio
	 * y sus fixtures.
	 */
	static StockLevel initial(UUID productId, Instant at) {
		return new StockLevel(productId, 0, 0L, at);
	}

	/**
	 * Aplica un ajuste y devuelve su movimiento, con la versión que tendrá el stock tras guardarse. Si algo falla no
	 * modifica nada: {@link IllegalArgumentException} (delta 0, fuera de ±{@value #MAX_ADJUSTMENT}, signo incompatible,
	 * nota demasiado larga o resultado mayor que {@link Integer#MAX_VALUE}) o {@link InsufficientStockException} (resultado bajo cero).
	 */
	public StockMovement adjust(AdjustmentReason reason, int delta, @Nullable String note, AdminRef by, Clock clock) {
		if (delta == 0 || Math.abs(delta) > MAX_ADJUSTMENT || !reason.accepts(delta)) {
			throw new IllegalArgumentException("delta no válido para el motivo");
		}
		String normalizedNote = StockMovement.normalizeNote(note);
		long result = (long) quantity + delta;
		if (result < 0) {
			throw new InsufficientStockException();
		}
		if (result > Integer.MAX_VALUE) {
			throw new IllegalArgumentException("el stock resultante supera el máximo representable");
		}
		this.quantity = (int) result;
		this.updatedAt = clock.instant();
		return StockMovement.record(this, delta, reason, normalizedNote, by, updatedAt, version + 1);
	}

	/**
	 * Reserva {@code quantity} unidades para una orden y devuelve su movimiento {@code ORDER}, con la versión que tendrá
	 * el stock tras guardarse. Si algo falla no modifica nada: {@link IllegalArgumentException} (cantidad no positiva)
	 * o {@link InsufficientStockException} (resultado bajo cero).
	 */
	public StockMovement reserve(int quantity, UUID orderId, Clock clock) {
		if (quantity <= 0) {
			throw new IllegalArgumentException("la cantidad a reservar debe ser positiva");
		}
		if (quantity > this.quantity) {
			throw new InsufficientStockException();
		}
		this.quantity -= quantity;
		this.updatedAt = clock.instant();
		return StockMovement.forOrder(this, -quantity, MovementReason.ORDER, orderId, updatedAt, version + 1);
	}

	/**
	 * Devuelve {@code quantity} unidades de una orden cancelada o expirada y su movimiento {@code RELEASE}. Si algo falla
	 * no modifica nada: {@link IllegalArgumentException} (cantidad no positiva o resultado mayor que
	 * {@link Integer#MAX_VALUE}).
	 */
	public StockMovement release(int quantity, UUID orderId, Clock clock) {
		if (quantity <= 0) {
			throw new IllegalArgumentException("la cantidad a liberar debe ser positiva");
		}
		long result = (long) this.quantity + quantity;
		if (result > Integer.MAX_VALUE) {
			throw new IllegalArgumentException("el stock resultante supera el máximo representable");
		}
		this.quantity = (int) result;
		this.updatedAt = clock.instant();
		return StockMovement.forOrder(this, quantity, MovementReason.RELEASE, orderId, updatedAt, version + 1);
	}

	/**
	 * Repone {@code quantity} unidades devueltas de una orden y su movimiento {@code RETURN}. Si algo falla no modifica
	 * nada: {@link IllegalArgumentException} (cantidad no positiva o resultado mayor que {@link Integer#MAX_VALUE}).
	 */
	public StockMovement restock(int quantity, UUID orderId, Clock clock) {
		if (quantity <= 0) {
			throw new IllegalArgumentException("la cantidad a reponer debe ser positiva");
		}
		long result = (long) this.quantity + quantity;
		if (result > Integer.MAX_VALUE) {
			throw new IllegalArgumentException("el stock resultante supera el máximo representable");
		}
		this.quantity = (int) result;
		this.updatedAt = clock.instant();
		return StockMovement.forOrder(this, quantity, MovementReason.RETURN, orderId, updatedAt, version + 1);
	}

	/** Indica si hay unidades disponibles; única fuente de la regla {@code quantity > 0} de la proyección del catálogo. */
	public boolean isInStock() {
		return quantity > 0;
	}

	/** Indica si la cantidad es menor o igual que el umbral de stock bajo. */
	public boolean isLow(int threshold) {
		return quantity <= threshold;
	}

}
