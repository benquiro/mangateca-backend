package com.mangateca.api.cart;

import com.mangateca.api.cart.domain.Cart;
import com.mangateca.api.cart.domain.CartItem;
import com.mangateca.api.cart.domain.CartRepository;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * API pública del módulo {@code cart}, consumida por {@code order}: vacía el carrito del cliente al crear la orden.
 * Corre siempre dentro de la transacción de quien la llama ({@code MANDATORY}) y bloquea el carrito igual que
 * {@code CartService}, de modo que dos creaciones simultáneas del mismo carrito se serializan (research R5).
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class CartCheckout {

	private final CartRepository cartRepository;

	private final Clock clock;

	public CartCheckout(CartRepository cartRepository, Clock clock) {
		this.cartRepository = cartRepository;
		this.clock = clock;
	}

	/**
	 * Copia las líneas del carrito en el orden de {@code position}, lo vacía y devuelve la copia. Sin carrito o sin
	 * líneas devuelve una lista vacía sin crear el carrito.
	 */
	public List<CartCheckoutItem> drain(UUID customerId) {
		Optional<Cart> found = cartRepository.findByCustomerId(customerId);
		if (found.isEmpty() || found.get().getItems().isEmpty()) {
			return List.of();
		}
		Cart cart = found.get();
		List<CartCheckoutItem> items = cart.getItems()
			.stream()
			.sorted(Comparator.comparingInt(CartItem::getPosition))
			.map(CartCheckout::toItem)
			.toList();
		cart.clear(clock.instant());
		return items;
	}

	private static CartCheckoutItem toItem(CartItem item) {
		return new CartCheckoutItem(item.getProductId(), item.getQuantity());
	}

}
