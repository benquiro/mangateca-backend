package com.mangateca.api.cart.application;

import com.mangateca.api.cart.domain.Cart;
import com.mangateca.api.cart.domain.CartRepository;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lectura del carrito del cliente con precio, publicación y stock vigentes (research R6). El cálculo vive en
 * {@link CartSummarizer}, compartido con el carrito de invitado.
 */
@Service
@PreAuthorize("hasRole('CUSTOMER')")
public class CartQueryService {

	private final CartRepository cartRepository;

	private final CartSummarizer summarizer;

	public CartQueryService(CartRepository cartRepository, CartSummarizer summarizer) {
		this.cartRepository = cartRepository;
		this.summarizer = summarizer;
	}

	/** Carrito vacío calculado con la política de envío vigente. */
	public CartSummary empty() {
		return summarizer.empty();
	}

	/** Carrito del cliente; sin carrito o sin líneas devuelve un resumen vacío sin crear la fila (FR-001). */
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public CartSummary get(UUID customerId) {
		return cartRepository.findWithItemsByCustomerId(customerId).map(summarizer::summarize).orElseGet(summarizer::empty);
	}

	/** Calcula el carrito dentro de la transacción del llamador. */
	public CartSummary summarize(Cart cart) {
		return summarizer.summarize(cart);
	}

}
