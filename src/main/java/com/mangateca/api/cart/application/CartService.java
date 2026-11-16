package com.mangateca.api.cart.application;

import com.mangateca.api.cart.domain.Cart;
import com.mangateca.api.cart.domain.CartRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Operaciones de escritura del carrito del cliente autenticado (rol {@code CUSTOMER}). Las reglas de línea viven en
 * {@link CartLines}, compartidas con el carrito de invitado.
 */
@Service
@PreAuthorize("hasRole('CUSTOMER')")
public class CartService {

	private final CartRepository cartRepository;

	private final CartQueryService cartQueryService;

	private final CartLines lines;

	private final Clock clock;

	public CartService(CartRepository cartRepository, CartQueryService cartQueryService, CartLines lines, Clock clock) {
		this.cartRepository = cartRepository;
		this.cartQueryService = cartQueryService;
		this.lines = lines;
		this.clock = clock;
	}

	/**
	 * Agrega unidades de un producto publicado. Producto inexistente o no publicado → 404 sin crear el carrito; el
	 * carrito nace aquí con {@code insertIfAbsent} (FR-001) y se revierte con cualquier rechazo posterior.
	 */
	@Transactional
	public CartSummary add(UUID customerId, AddCartItemCommand command) {
		lines.requirePublished(command.productId());
		Instant now = clock.instant();
		cartRepository.insertIfAbsent(UUID.randomUUID(), customerId, now);
		return lines.add(lockedCart(customerId), command, now);
	}

	/**
	 * Fija la cantidad absoluta de una línea. Sin carrito, sin la línea o con el producto no publicado (línea
	 * UNAVAILABLE) → 404; reducir siempre se acepta (FR-012).
	 */
	@Transactional
	public CartSummary changeQuantity(UUID customerId, UUID productId, int quantity) {
		return lines.changeQuantity(lockedCart(customerId), productId, quantity);
	}

	/** Quita la línea del producto en cualquier estado; sin carrito o sin la línea → 404 (FR-013). */
	@Transactional
	public CartSummary remove(UUID customerId, UUID productId) {
		return lines.remove(lockedCart(customerId), productId);
	}

	/** Vacía el carrito; sin carrito responde vacío sin crear la fila (FR-014). */
	@Transactional
	public CartSummary clear(UUID customerId) {
		return cartRepository.findByCustomerId(customerId).map(cart -> {
			cart.clear(clock.instant());
			return cartQueryService.summarize(cart);
		}).orElseGet(cartQueryService::empty);
	}

	private Cart lockedCart(UUID customerId) {
		return cartRepository.findByCustomerId(customerId).orElseThrow(CartNotFoundException::new);
	}

}
