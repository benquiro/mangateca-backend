package com.mangateca.api.cart.domain;

import com.mangateca.api.cart.domain.CartRuleViolation.LineQuantityExceeded;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;

/** Línea del carrito: un producto con su cantidad. Solo la modifica {@link Cart}. */
@Entity
@Table(name = "cart_items")
@Getter
public class CartItem {

	@Id
	private UUID id;

	@Getter(AccessLevel.NONE)
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "cart_id", nullable = false, updatable = false)
	private Cart cart;

	@Column(name = "product_id", nullable = false, updatable = false)
	private UUID productId;

	@Column(nullable = false)
	private int quantity;

	/** Orden del primer agregado (research R8). */
	@Column(nullable = false, updatable = false)
	private int position;

	@Column(name = "added_at", nullable = false, updatable = false)
	private Instant addedAt;

	protected CartItem() {
		// JPA
	}

	private CartItem(Cart cart, UUID productId, int quantity, int position, Instant addedAt) {
		this.id = UUID.randomUUID();
		this.cart = cart;
		this.productId = productId;
		this.quantity = validQuantity(quantity);
		this.position = position;
		this.addedAt = addedAt;
	}

	static CartItem create(Cart cart, UUID productId, int quantity, int position, Instant addedAt) {
		return new CartItem(cart, productId, quantity, position, addedAt);
	}

	void increase(int units) {
		changeTo(quantity + units);
	}

	void changeTo(int newQuantity) {
		this.quantity = validQuantity(newQuantity);
	}

	private static int validQuantity(int quantity) {
		if (quantity < 1 || quantity > Cart.MAX_LINE_QUANTITY) {
			throw new LineQuantityExceeded();
		}
		return quantity;
	}

}
