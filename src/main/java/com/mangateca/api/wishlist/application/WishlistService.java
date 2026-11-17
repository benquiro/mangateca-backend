package com.mangateca.api.wishlist.application;

import com.mangateca.api.catalog.CatalogProducts;
import com.mangateca.api.catalog.ProductSaleInfo;
import com.mangateca.api.catalog.ProductStatus;
import com.mangateca.api.inventory.InventoryStock;
import com.mangateca.api.wishlist.domain.WishlistFullException;
import com.mangateca.api.wishlist.domain.WishlistItem;
import com.mangateca.api.wishlist.domain.WishlistItemId;
import com.mangateca.api.wishlist.domain.WishlistItemRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Lista de deseos del cliente autenticado: altas y bajas idempotentes y consultas con datos actuales. */
@Service
@Transactional
@PreAuthorize("hasRole('CUSTOMER')")
public class WishlistService {

	private static final Logger log = LoggerFactory.getLogger(WishlistService.class);

	private final WishlistItemRepository items;

	private final CatalogProducts catalog;

	private final InventoryStock stock;

	private final Clock clock;

	public WishlistService(WishlistItemRepository items, CatalogProducts catalog, InventoryStock stock, Clock clock) {
		this.items = items;
		this.catalog = catalog;
		this.stock = stock;
		this.clock = clock;
	}

	/**
	 * Añade el producto a la lista. Orden (R7, R8): producto existe y {@code PUBLISHED} (404) → bloqueo del cliente →
	 * ya está (retorno sin comprobar capacidad, FR-003) → lista llena (409) → alta idempotente.
	 */
	public void add(UUID customerId, UUID productId) {
		List<ProductSaleInfo> found = catalog.findSaleInfoById(List.of(productId));
		if (found.isEmpty() || found.getFirst().status() != ProductStatus.PUBLISHED) {
			throw new WishlistProductNotFoundException();
		}
		items.lockCustomer(customerId.getMostSignificantBits());
		if (items.existsById(new WishlistItemId(customerId, productId))) {
			return;
		}
		try {
			WishlistItem.checkCapacity(items.countByIdCustomerId(customerId));
		}
		catch (WishlistFullException ex) {
			throw new WishlistFullProblem();
		}
		items.insertIfAbsent(customerId, productId, Instant.now(clock));
	}

	/** Quita el producto de la lista, sin comprobar su estado ni que esté en ella (FR-005). */
	public void remove(UUID customerId, UUID productId) {
		items.deleteByCustomerAndProduct(customerId, productId);
	}

	/**
	 * Página de la lista, de la más reciente a la más antigua, con datos actuales del producto: 1 consulta de productos y
	 * 1 de unidades por página (R9). Un producto que ya no existe se omite y se avisa en el log con su ID.
	 */
	@Transactional(readOnly = true)
	public Page<WishlistEntry> page(UUID customerId, Pageable pageable) {
		Page<WishlistItem> page = items.findPageByCustomer(customerId, pageable);
		List<UUID> ids = page.getContent().stream().map(item -> item.getId().productId()).toList();
		Map<UUID, ProductAvailability> products = ProductAvailability.load(catalog, stock, ids);
		List<WishlistEntry> entries = page.getContent().stream().flatMap(item -> {
			UUID productId = item.getId().productId();
			ProductAvailability product = products.get(productId);
			if (product == null) {
				log.warn("El producto {} de una lista de deseos ya no existe y se omite de la página", productId);
				return Stream.<WishlistEntry>empty();
			}
			return Stream.of(new WishlistEntry(productId, product.title(), product.coverUrl(),
					product.price(), product.available(), item.getAddedAt(), product.offer()));
		}).toList();
		return new PageImpl<>(entries, pageable, page.getTotalElements());
	}

	/** De los productos pedidos, los que están en la lista del cliente, sea cual sea su estado (FR-008). */
	@Transactional(readOnly = true)
	public Set<UUID> productIdsIn(UUID customerId, Collection<UUID> productIds) {
		Set<UUID> distinct = new LinkedHashSet<>(productIds);
		if (distinct.isEmpty()) {
			return Set.of();
		}
		return new LinkedHashSet<>(items.findProductIdsIn(customerId, distinct));
	}

}
