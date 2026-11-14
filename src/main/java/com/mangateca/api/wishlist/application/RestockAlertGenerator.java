package com.mangateca.api.wishlist.application;

import com.mangateca.api.catalog.CatalogProducts;
import com.mangateca.api.catalog.ProductSaleInfo;
import com.mangateca.api.catalog.ProductStatus;
import com.mangateca.api.inventory.StockReplenished;
import com.mangateca.api.wishlist.domain.RestockAlertRepository;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Genera los avisos de vuelta de stock al publicarse {@link StockReplenished} (FR-009 a FR-012). Corre tras el commit
 * del ajuste, en su propia transacción y sin usuario, por eso no lleva {@code @PreAuthorize}. Una excepción no se
 * captura: la publicación queda incompleta y se reintenta al reiniciar, sin revertir el ajuste (R4). Los logs llevan
 * el ID del producto y el número de avisos, nunca IDs de clientes (R14). Tras insertar, entrega al notificador los
 * clientes con aviso nuevo para el correo de reposición (feature 012, FR-026).
 */
@Component
public class RestockAlertGenerator {

	private static final Logger log = LoggerFactory.getLogger(RestockAlertGenerator.class);

	private final CatalogProducts catalog;

	private final RestockAlertRepository alerts;

	private final RestockEmailNotifier emailNotifier;

	public RestockAlertGenerator(CatalogProducts catalog, RestockAlertRepository alerts,
			RestockEmailNotifier emailNotifier) {
		this.catalog = catalog;
		this.alerts = alerts;
		this.emailNotifier = emailNotifier;
	}

	@ApplicationModuleListener
	public void on(StockReplenished event) {
		List<ProductSaleInfo> found = catalog.findSaleInfoById(List.of(event.productId()));
		if (found.isEmpty() || found.getFirst().status() != ProductStatus.PUBLISHED) {
			log.debug("Producto {} agotado repuesto pero no publicado: sin avisos", event.productId());
			return;
		}
		List<UUID> notified = alerts.insertForWishers(event.productId(), event.stockVersion(), event.occurredAt());
		log.info("Producto {} repuesto (versión {}): {} avisos generados", event.productId(), event.stockVersion(),
				notified.size());
		// Feature 012: el correo sale solo para los avisos nuevos; en un reintento del evento no hay ninguno.
		this.emailNotifier.sendRestockEmails(event.productId(), found.getFirst().title(), notified, event.occurredAt());
	}

}
