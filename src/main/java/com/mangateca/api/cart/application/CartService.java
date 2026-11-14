package com.mangateca.api.cart.application;

import com.mangateca.api.cart.domain.Cart;
import com.mangateca.api.cart.domain.CartRepository;
import com.mangateca.api.cart.domain.CartRuleViolation;
import com.mangateca.api.cart.domain.CartRuleViolation.CartFull;
import com.mangateca.api.cart.domain.CartRuleViolation.InsufficientStock;
import com.mangateca.api.cart.domain.CartRuleViolation.LineNotFound;
import com.mangateca.api.cart.domain.CartRuleViolation.LineQuantityExceeded;
import com.mangateca.api.cart.domain.CartRuleViolation.OutOfStock;
import com.mangateca.api.catalog.CatalogProducts;
import com.mangateca.api.catalog.ProductSaleInfo;
import com.mangateca.api.catalog.ProductStatus;
import com.mangateca.api.inventory.InventoryStock;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.ErrorResponseException;

/**
 * Escrituras del carrito. Cada operación bloquea la fila del carrito del cliente ({@code SELECT … FOR UPDATE}) y
 * valida contra el stock vigente sin reservarlo ni escribirlo (research R5, R7; FR-018). Todo rechazo revierte la
 * transacción completa.
 */
@Service
@PreAuthorize("hasRole('CUSTOMER')")
public class CartService {

	private final CartRepository cartRepository;

	private final CartQueryService cartQueryService;

	private final CatalogProducts catalogProducts;

	private final InventoryStock inventoryStock;

	private final Clock clock;

	public CartService(CartRepository cartRepository, CartQueryService cartQueryService,
			CatalogProducts catalogProducts, InventoryStock inventoryStock, Clock clock) {
		this.cartRepository = cartRepository;
		this.cartQueryService = cartQueryService;
		this.catalogProducts = catalogProducts;
		this.inventoryStock = inventoryStock;
		this.clock = clock;
	}

	/**
	 * Agrega unidades de un producto publicado. Producto inexistente o no publicado → 404 sin crear el carrito; el
	 * carrito nace aquí con {@code insertIfAbsent} (FR-001) y se revierte con cualquier rechazo posterior.
	 */
	@Transactional
	public CartSummary add(UUID customerId, AddCartItemCommand command) {
		UUID productId = command.productId();
		requirePublished(productId);
		Instant now = clock.instant();
		cartRepository.insertIfAbsent(UUID.randomUUID(), customerId, now);
		Cart cart = lockedCart(customerId);
		int stock = stockOf(productId);
		try {
			cart.add(productId, command.quantity(), stock, now);
		}
		catch (CartRuleViolation violation) {
			throw translate(violation);
		}
		return cartQueryService.summarize(cart);
	}

	/**
	 * Fija la cantidad absoluta de una línea. Sin carrito, sin la línea o con el producto no publicado (línea
	 * UNAVAILABLE) → 404; reducir siempre se acepta (FR-012).
	 */
	@Transactional
	public CartSummary changeQuantity(UUID customerId, UUID productId, int quantity) {
		Cart cart = lockedCart(customerId);
		boolean inCart = cart.getItems().stream().anyMatch(item -> item.getProductId().equals(productId));
		if (!inCart) {
			throw new CartNotFoundException();
		}
		requirePublished(productId);
		int stock = stockOf(productId);
		try {
			cart.changeQuantity(productId, quantity, stock, clock.instant());
		}
		catch (CartRuleViolation violation) {
			throw translate(violation);
		}
		return cartQueryService.summarize(cart);
	}

	/** Quita la línea del producto en cualquier estado; sin carrito o sin la línea → 404 (FR-013). */
	@Transactional
	public CartSummary remove(UUID customerId, UUID productId) {
		Cart cart = lockedCart(customerId);
		try {
			cart.remove(productId, clock.instant());
		}
		catch (CartRuleViolation violation) {
			throw translate(violation);
		}
		return cartQueryService.summarize(cart);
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

	private void requirePublished(UUID productId) {
		List<ProductSaleInfo> products = catalogProducts.findSaleInfoById(List.of(productId));
		if (products.isEmpty() || products.get(0).status() != ProductStatus.PUBLISHED) {
			throw new CartNotFoundException();
		}
	}

	private int stockOf(UUID productId) {
		return inventoryStock.quantitiesOf(List.of(productId)).getOrDefault(productId, 0);
	}

	private static ErrorResponseException translate(CartRuleViolation violation) {
		return switch (violation) {
			case LineQuantityExceeded _ -> new CartLineQuantityException();
			case OutOfStock _ -> new ProductOutOfStockException();
			case InsufficientStock _ -> new CartInsufficientStockException();
			case CartFull _ -> new CartFullException();
			case LineNotFound _ -> new CartNotFoundException();
		};
	}

}
