package com.mangateca.api.cart.domain;

import com.mangateca.api.cart.domain.CartRuleViolation.CartFull;
import com.mangateca.api.cart.domain.CartRuleViolation.InsufficientStock;
import com.mangateca.api.cart.domain.CartRuleViolation.LineNotFound;
import com.mangateca.api.cart.domain.CartRuleViolation.LineQuantityExceeded;
import com.mangateca.api.cart.domain.CartRuleViolation.OutOfStock;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import org.jspecify.annotations.Nullable;

/**
 * Carrito de un cliente (agregado). Las reglas de cantidad, stock y número de líneas viven aquí; el stock vigente y la
 * publicación los aporta la capa de aplicación (data-model §2, research R7).
 */
@Entity
@Table(name = "carts")
@Getter
public class Cart {

	/** Máximo de unidades por línea (FR-007). */
	public static final int MAX_LINE_QUANTITY = 10;

	/** Máximo de productos distintos (FR-007). */
	public static final int MAX_LINES = 50;

	@Id
	private UUID id;

	@Column(name = "customer_id", nullable = false, updatable = false)
	private UUID customerId;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Getter(AccessLevel.NONE)
	@OneToMany(mappedBy = "cart", cascade = CascadeType.ALL, orphanRemoval = true)
	@OrderBy("position")
	private List<CartItem> items = new ArrayList<>();

	protected Cart() {
		// JPA
	}

	private Cart(UUID customerId, Instant now) {
		this.id = UUID.randomUUID();
		this.customerId = customerId;
		this.createdAt = now;
		this.updatedAt = now;
	}

	/** Carrito vacío en memoria. En producción la fila nace con {@code CartRepository.insertIfAbsent} (research R5). */
	public static Cart open(UUID customerId, Instant now) {
		return new Cart(customerId, now);
	}

	/** Líneas en el orden del primer agregado; la lista no es modificable. */
	public List<CartItem> getItems() {
		return Collections.unmodifiableList(items);
	}

	/**
	 * Agrega unidades de un producto: suma sobre su línea o crea una al final. Comprueba, en orden, la cantidad
	 * resultante (1..{@value #MAX_LINE_QUANTITY}), el stock (agotado y luego insuficiente) y el máximo de líneas. Un
	 * rechazo no modifica nada.
	 */
	public void add(UUID productId, int quantity, int stock, Instant now) {
		@Nullable CartItem existing = find(productId);
		long resulting = (long) (existing == null ? 0 : existing.getQuantity()) + quantity;
		if (quantity < 1 || resulting > MAX_LINE_QUANTITY) {
			throw new LineQuantityExceeded();
		}
		if (stock <= 0) {
			throw new OutOfStock();
		}
		if (resulting > stock) {
			throw new InsufficientStock();
		}
		if (existing == null) {
			if (items.size() >= MAX_LINES) {
				throw new CartFull();
			}
			items.add(CartItem.create(this, productId, quantity, nextPosition(), now));
		}
		else {
			existing.increase(quantity);
		}
		this.updatedAt = now;
	}

	/**
	 * Fija la cantidad de una línea existente. Reducirla siempre se acepta; si no se reduce y supera el stock se
	 * rechaza como agotado (stock 0) o stock insuficiente (FR-012).
	 */
	public void changeQuantity(UUID productId, int quantity, int stock, Instant now) {
		CartItem item = require(productId);
		if (quantity < 1 || quantity > MAX_LINE_QUANTITY) {
			throw new LineQuantityExceeded();
		}
		if (quantity >= item.getQuantity() && quantity > stock) {
			throw stock <= 0 ? new OutOfStock() : new InsufficientStock();
		}
		item.changeTo(quantity);
		this.updatedAt = now;
	}

	/** Quita la línea del producto en cualquier estado; las posiciones de las demás no cambian. */
	public void remove(UUID productId, Instant now) {
		items.remove(require(productId));
		this.updatedAt = now;
	}

	/** Quita todas las líneas; el carrito sigue existiendo. */
	public void clear(Instant now) {
		if (items.isEmpty()) {
			return;
		}
		items.clear();
		this.updatedAt = now;
	}

	private @Nullable CartItem find(UUID productId) {
		for (CartItem item : items) {
			if (item.getProductId().equals(productId)) {
				return item;
			}
		}
		return null;
	}

	private CartItem require(UUID productId) {
		CartItem item = find(productId);
		if (item == null) {
			throw new LineNotFound();
		}
		return item;
	}

	/**
	 * Máximo + 1 sobre las líneas presentes: no rellena huecos intermedios, pero si se quitó la última línea su número
	 * puede repetirse. El orden visible no cambia (V6 no guarda una marca máxima por carrito).
	 */
	private int nextPosition() {
		return items.stream().mapToInt(CartItem::getPosition).max().orElse(0) + 1;
	}

}
