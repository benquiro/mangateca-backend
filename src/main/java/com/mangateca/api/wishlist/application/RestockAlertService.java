package com.mangateca.api.wishlist.application;

import com.mangateca.api.catalog.CatalogProducts;
import com.mangateca.api.inventory.InventoryStock;
import com.mangateca.api.wishlist.domain.RestockAlert;
import com.mangateca.api.wishlist.domain.RestockAlertRepository;
import java.util.List;
import java.util.Map;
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

/** Avisos de vuelta de stock del cliente autenticado: consultar, contar y marcar como leídos. */
@Service
@Transactional
@PreAuthorize("hasRole('CUSTOMER')")
public class RestockAlertService {

	private static final Logger log = LoggerFactory.getLogger(RestockAlertService.class);

	private final RestockAlertRepository alerts;

	private final CatalogProducts catalog;

	private final InventoryStock stock;

	public RestockAlertService(RestockAlertRepository alerts, CatalogProducts catalog, InventoryStock stock) {
		this.alerts = alerts;
		this.catalog = catalog;
		this.stock = stock;
	}

	/**
	 * Página de avisos, del más reciente al más antiguo, con datos actuales del producto: 1 consulta de productos y 1 de
	 * unidades por página (R9). Un producto que ya no existe se omite y se avisa en el log con su ID.
	 */
	@Transactional(readOnly = true)
	public Page<RestockAlertView> page(UUID customerId, Pageable pageable) {
		Page<RestockAlert> page = alerts.findPageByCustomer(customerId, pageable);
		List<UUID> ids = page.getContent().stream().map(RestockAlert::getProductId).distinct().toList();
		Map<UUID, ProductAvailability> products = ProductAvailability.load(catalog, stock, ids);
		List<RestockAlertView> views = page.getContent().stream().flatMap(alert -> {
			ProductAvailability product = products.get(alert.getProductId());
			if (product == null) {
				log.warn("El producto {} de un aviso ya no existe y se omite de la página", alert.getProductId());
				return Stream.<RestockAlertView>empty();
			}
			return Stream.of(new RestockAlertView(alert.getId(), alert.getProductId(), product.title(),
					product.coverUrl(), product.available(), alert.getCreatedAt(), alert.isRead()));
		}).toList();
		return new PageImpl<>(views, pageable, page.getTotalElements());
	}

	@Transactional(readOnly = true)
	public long unreadCount(UUID customerId) {
		return alerts.countByCustomerIdAndReadFalse(customerId);
	}

	/** Marca el aviso propio como leído; uno ya leído cuenta como éxito, uno ajeno o inexistente → 404 (FR-016). */
	public void markRead(UUID customerId, UUID alertId) {
		if (alerts.markRead(alertId, customerId) == 0) {
			throw new RestockAlertNotFoundException();
		}
	}

	public void markAllRead(UUID customerId) {
		alerts.markAllRead(customerId);
	}

}
