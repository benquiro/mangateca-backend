package com.mangateca.api.wishlist.domain;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import lombok.Getter;

/**
 * Producto guardado en la lista de deseos de un cliente (data-model). La invariante de capacidad vive aquí; el estado
 * del producto y la serialización de altas simultáneas se resuelven en la aplicación (R7, R8).
 */
@Entity
@Table(name = "wishlist_items")
@Getter
public class WishlistItem {

	/** Máximo de productos por lista (FR-004). */
	public static final int MAX_ITEMS = 100;

	@EmbeddedId
	private WishlistItemId id;

	@Column(name = "added_at", nullable = false)
	private Instant addedAt;

	protected WishlistItem() {
		// JPA
	}

	private WishlistItem(WishlistItemId id, Instant addedAt) {
		this.id = id;
		this.addedAt = addedAt;
	}

	/** Elemento nuevo; cualquier argumento nulo → {@link NullPointerException}. */
	public static WishlistItem create(UUID customerId, UUID productId, Instant at) {
		Objects.requireNonNull(customerId, "customerId");
		Objects.requireNonNull(productId, "productId");
		Objects.requireNonNull(at, "at");
		return new WishlistItem(new WishlistItemId(customerId, productId), at);
	}

	/** Falla con {@link WishlistFullException} si la lista ya tiene {@link #MAX_ITEMS} elementos o más. */
	public static void checkCapacity(long currentCount) {
		if (currentCount >= MAX_ITEMS) {
			throw new WishlistFullException();
		}
	}

}
