package com.mangateca.api.wishlist.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.util.UUID;

/** Clave compuesta de un elemento de la lista: cliente y producto. */
@Embeddable
public record WishlistItemId(@Column(name = "customer_id", nullable = false) UUID customerId,
		@Column(name = "product_id", nullable = false) UUID productId) {

}
