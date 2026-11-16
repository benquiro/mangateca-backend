package com.mangateca.api.cart.application;

import com.mangateca.api.cart.domain.Cart;
import com.mangateca.api.cart.domain.CartItem;
import com.mangateca.api.cart.domain.CartRepository;
import com.mangateca.api.cart.domain.GuestCartToken;
import com.mangateca.api.cart.domain.MergeResult;
import com.mangateca.api.catalog.CatalogProducts;
import com.mangateca.api.catalog.ProductSaleInfo;
import com.mangateca.api.catalog.ProductStatus;
import com.mangateca.api.inventory.InventoryStock;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fusiona un carrito de invitado en el del cliente autenticado (feature 034, US7, FR-018, research R12). Bloquea
 * primero el carrito del cliente y después el del invitado (orden fijo, sin interbloqueos). La fusión es idempotente:
 * el invitado se borra en la misma transacción, así que repetirla con la misma credencial responde 404 sin tocar el
 * carrito del cliente.
 */
@Service
@PreAuthorize("hasRole('CUSTOMER')")
public class CartMergeService {

	private final CartRepository cartRepository;

	private final CartSummarizer summarizer;

	private final CatalogProducts catalogProducts;

	private final InventoryStock inventoryStock;

	private final Clock clock;

	public CartMergeService(CartRepository cartRepository, CartSummarizer summarizer,
			CatalogProducts catalogProducts, InventoryStock inventoryStock, Clock clock) {
		this.cartRepository = cartRepository;
		this.summarizer = summarizer;
		this.catalogProducts = catalogProducts;
		this.inventoryStock = inventoryStock;
		this.clock = clock;
	}

	/**
	 * Suma las líneas del invitado a las del cliente, recortadas a 10 por línea, al stock vigente y a 50 líneas. Una
	 * credencial inválida, caducada o ya fusionada → 404 y el carrito del cliente queda intacto (incluso sin crearse).
	 */
	@Transactional
	public MergeOutcome merge(UUID customerId, String token) {
		Instant now = this.clock.instant();
		this.cartRepository.insertIfAbsent(UUID.randomUUID(), customerId, now);
		Cart customerCart = this.cartRepository.findByCustomerId(customerId).orElseThrow(CartNotFoundException::new);
		Cart guestCart = this.cartRepository.findByGuestTokenHashForUpdate(GuestCartToken.hash(token))
			.filter(found -> !found.isExpiredAt(now))
			.orElseThrow(CartNotFoundException::new);
		MergeResult result = customerCart.absorb(guestCart, sellableStock(guestCart), now);
		this.cartRepository.delete(guestCart);
		return new MergeOutcome(this.summarizer.summarize(customerCart), result);
	}

	/** Stock vigente de los productos del invitado; un producto no publicado no figura (se trata como no vendible). */
	private Map<UUID, Integer> sellableStock(Cart guestCart) {
		List<UUID> ids = guestCart.getItems().stream().map(CartItem::getProductId).toList();
		Map<UUID, Integer> quantities = this.inventoryStock.quantitiesOf(ids);
		Map<UUID, Integer> stock = new HashMap<>();
		for (ProductSaleInfo product : this.catalogProducts.findSaleInfoById(ids)) {
			if (product.status() == ProductStatus.PUBLISHED) {
				stock.put(product.id(), quantities.getOrDefault(product.id(), 0));
			}
		}
		return stock;
	}

}
