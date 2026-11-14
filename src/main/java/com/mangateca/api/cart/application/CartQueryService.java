package com.mangateca.api.cart.application;

import com.mangateca.api.cart.ShippingPolicy;
import com.mangateca.api.cart.domain.Cart;
import com.mangateca.api.cart.domain.CartItem;
import com.mangateca.api.cart.domain.CartLineStatus;
import com.mangateca.api.cart.domain.CartRepository;
import com.mangateca.api.catalog.CatalogProducts;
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
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lectura del carrito con precio, publicación y stock vigentes: tres sentencias fijas (carrito con líneas, catálogo en
 * lote, stock en lote), sin N+1 (research R6).
 */
@Service
@PreAuthorize("hasRole('CUSTOMER')")
public class CartQueryService {

	private final CartRepository cartRepository;

	private final CatalogProducts catalogProducts;

	private final InventoryStock inventoryStock;

	private final ShippingPolicy shippingPolicy;

	public CartQueryService(CartRepository cartRepository, CatalogProducts catalogProducts,
			InventoryStock inventoryStock, ShippingPolicy shippingPolicy) {
		this.cartRepository = cartRepository;
		this.catalogProducts = catalogProducts;
		this.inventoryStock = inventoryStock;
		this.shippingPolicy = shippingPolicy;
	}

	/** Carrito vacío calculado con la política de envío vigente. */
	public CartSummary empty() {
		return CartSummary.of(List.of(), shippingPolicy);
	}

	/** Carrito del cliente; sin carrito o sin líneas devuelve un resumen vacío sin crear la fila (FR-001). */
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public CartSummary get(UUID customerId) {
		return cartRepository.findWithItemsByCustomerId(customerId).map(this::summarize).orElseGet(this::empty);
	}

	/**
	 * Calcula el carrito dentro de la transacción del llamador. Una línea cuyo producto ya no existe se omite (la
	 * cascada de {@code cart_items_product_id_fkey} la hace inalcanzable).
	 */
	public CartSummary summarize(Cart cart) {
		List<CartItem> items = cart.getItems();
		if (items.isEmpty()) {
			return empty();
		}
		List<UUID> ids = items.stream().map(CartItem::getProductId).toList();
		Map<UUID, ProductSaleInfo> products = catalogProducts.findSaleInfoById(ids)
			.stream()
			.collect(Collectors.toMap(ProductSaleInfo::id, Function.identity()));
		Map<UUID, Integer> stock = inventoryStock.quantitiesOf(ids);
		List<CartLine> lines = new ArrayList<>(items.size());
		for (CartItem item : items) {
			ProductSaleInfo product = products.get(item.getProductId());
			if (product != null) {
				lines.add(toLine(item, product, stock.getOrDefault(item.getProductId(), 0)));
			}
		}
		return CartSummary.of(lines, shippingPolicy);
	}

	private static CartLine toLine(CartItem item, ProductSaleInfo product, int stock) {
		CartLineStatus status = CartLineStatus.of(product.status(), stock, item.getQuantity());
		@Nullable BigDecimal unitPrice = status.showsPrice() ? product.price() : null;
		@Nullable BigDecimal subtotal = unitPrice == null ? null
				: unitPrice.multiply(BigDecimal.valueOf(item.getQuantity()));
		return new CartLine(item.getProductId(), product.title(), product.coverUrl(), unitPrice, item.getQuantity(),
				subtotal, status);
	}

}
