package com.mangateca.api.wishlist.application;

import com.mangateca.api.catalog.CatalogProducts;
import com.mangateca.api.catalog.ProductSaleInfo;
import com.mangateca.api.catalog.ProductStatus;
import com.mangateca.api.inventory.InventoryStock;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Título, portada, precio y disponibilidad actuales de un producto. {@code price} solo existe si el producto está
 * {@code PUBLISHED} (también agotado); {@code available} exige {@code PUBLISHED} y al menos 1 unidad. Nunca expone las
 * unidades (FR-006, FR-007).
 */
record ProductAvailability(String title, String coverUrl, @Nullable BigDecimal price, boolean available,
		ProductSaleInfo.@Nullable Offer offer) {

	/**
	 * Carga por lote los datos de los productos pedidos: 1 {@code findSaleInfoById} y 1 {@code quantitiesOf}. Los
	 * productos que ya no existen no aparecen en el mapa (R9). Sin IDs no consulta nada.
	 */
	static Map<UUID, ProductAvailability> load(CatalogProducts catalog, InventoryStock stock, Collection<UUID> ids) {
		if (ids.isEmpty()) {
			return Map.of();
		}
		Map<UUID, Integer> quantities = stock.quantitiesOf(ids);
		Map<UUID, ProductAvailability> result = new HashMap<>();
		for (ProductSaleInfo info : catalog.findSaleInfoById(ids)) {
			boolean published = info.status() == ProductStatus.PUBLISHED;
			boolean available = published && quantities.getOrDefault(info.id(), 0) >= 1;
			result.put(info.id(),
					new ProductAvailability(info.title(), info.coverUrl(), published ? info.price() : null, available,
							published ? info.offer() : null));
		}
		return Map.copyOf(result);
	}

}
