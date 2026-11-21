package com.mangateca.api.cart.application;

import com.mangateca.api.cart.ShippingPolicy;
import com.mangateca.api.cart.domain.Cart;
import com.mangateca.api.cart.domain.CartItem;
import com.mangateca.api.cart.domain.CartLineStatus;
import com.mangateca.api.catalog.CatalogProducts;
import com.mangateca.api.catalog.ProductCredits;
import com.mangateca.api.catalog.ProductSaleInfo;
import com.mangateca.api.inventory.InventoryStock;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Cálculo del carrito con precio, publicación y stock vigentes: dos sentencias en lote (catálogo y stock), sin N+1
 * (research R6). Sin autorización propia: lo usan el carrito del cliente ({@code CUSTOMER}) y el de invitado
 * (anónimo), cada uno protegido por su propia entrada.
 */
@Component
class CartSummarizer {

	private final CatalogProducts catalogProducts;

	private final InventoryStock inventoryStock;

	private final ShippingPolicy shippingPolicy;

	CartSummarizer(CatalogProducts catalogProducts, InventoryStock inventoryStock, ShippingPolicy shippingPolicy) {
		this.catalogProducts = catalogProducts;
		this.inventoryStock = inventoryStock;
		this.shippingPolicy = shippingPolicy;
	}

	/** Carrito vacío calculado con la política de envío vigente. */
	CartSummary empty() {
		return CartSummary.of(List.of(), shippingPolicy);
	}

	/**
	 * Calcula el carrito dentro de la transacción del llamador. Una línea cuyo producto ya no existe se omite (la
	 * cascada de {@code cart_items_product_id_fkey} la hace inalcanzable).
	 */
	CartSummary summarize(Cart cart) {
		List<CartItem> items = cart.getItems();
		if (items.isEmpty()) {
			return empty();
		}
		List<UUID> ids = items.stream().map(CartItem::getProductId).toList();
		Map<UUID, ProductSaleInfo> products = catalogProducts.findSaleInfoById(ids)
			.stream()
			.collect(Collectors.toMap(ProductSaleInfo::id, Function.identity()));
		Map<UUID, ProductCredits> credits = catalogProducts.findCreditsById(ids);
		Map<UUID, Integer> stock = inventoryStock.quantitiesOf(ids);
		List<CartLine> lines = new ArrayList<>(items.size());
		for (CartItem item : items) {
			ProductSaleInfo product = products.get(item.getProductId());
			if (product != null) {
				lines.add(toLine(item, product, stock.getOrDefault(item.getProductId(), 0),
						credits.get(item.getProductId())));
			}
		}
		return CartSummary.of(lines, shippingPolicy);
	}

	private static CartLine toLine(CartItem item, ProductSaleInfo product, int stock,
			@Nullable ProductCredits credits) {
		CartLineStatus status = CartLineStatus.of(product.status(), stock, item.getQuantity());
		@Nullable BigDecimal unitPrice = status.showsPrice() ? product.price() : null;
		@Nullable BigDecimal subtotal = unitPrice == null ? null
				: unitPrice.multiply(BigDecimal.valueOf(item.getQuantity()));
		return new CartLine(item.getProductId(), product.title(), product.coverUrl(), unitPrice, item.getQuantity(),
				subtotal, status, credits == null ? List.of() : credits.authors(),
				credits == null ? null : credits.publisher());
	}

}
