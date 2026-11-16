package com.mangateca.api.cart.application;

import com.mangateca.api.cart.domain.Cart;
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
import org.springframework.stereotype.Component;
import org.springframework.web.ErrorResponseException;

/**
 * Reglas de línea del carrito (producto vendible, cantidad, stock, máximo de líneas) sobre un carrito ya bloqueado, sea
 * de cliente o de invitado. Única implementación compartida por {@link CartService} (rol {@code CUSTOMER}) y
 * {@link GuestCartService} (anónimo): no lleva autorización propia, la exige quien la llama.
 */
@Component
class CartLines {

	private final CartSummarizer summarizer;

	private final CatalogProducts catalogProducts;

	private final InventoryStock inventoryStock;

	private final Clock clock;

	CartLines(CartSummarizer summarizer, CatalogProducts catalogProducts, InventoryStock inventoryStock,
			Clock clock) {
		this.summarizer = summarizer;
		this.catalogProducts = catalogProducts;
		this.inventoryStock = inventoryStock;
		this.clock = clock;
	}

	/** Producto inexistente o no publicado → 404 indistinguible del resto de 404 del carrito. */
	void requirePublished(UUID productId) {
		List<ProductSaleInfo> products = catalogProducts.findSaleInfoById(List.of(productId));
		if (products.isEmpty() || products.get(0).status() != ProductStatus.PUBLISHED) {
			throw new CartNotFoundException();
		}
	}

	/** Agrega a un carrito ya bloqueado con las reglas de cantidad, stock y líneas. */
	CartSummary add(Cart cart, AddCartItemCommand command, Instant now) {
		int stock = stockOf(command.productId());
		try {
			cart.add(command.productId(), command.quantity(), stock, now);
		}
		catch (CartRuleViolation violation) {
			throw translate(violation);
		}
		return summarizer.summarize(cart);
	}

	/**
	 * Fija la cantidad absoluta de una línea. Sin la línea o con el producto no publicado (línea UNAVAILABLE) → 404;
	 * reducir siempre se acepta (FR-012).
	 */
	CartSummary changeQuantity(Cart cart, UUID productId, int quantity) {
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
		return summarizer.summarize(cart);
	}

	/** Quita la línea del producto en cualquier estado; sin la línea → 404 (FR-013). */
	CartSummary remove(Cart cart, UUID productId) {
		try {
			cart.remove(productId, clock.instant());
		}
		catch (CartRuleViolation violation) {
			throw translate(violation);
		}
		return summarizer.summarize(cart);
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
