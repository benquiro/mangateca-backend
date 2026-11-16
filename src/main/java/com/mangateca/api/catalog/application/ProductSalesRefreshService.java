package com.mangateca.api.catalog.application;

import com.mangateca.api.catalog.ProductMetrics;
import com.mangateca.api.catalog.RecentProductSales;
import com.mangateca.api.platform.SharedGenerations;
import com.mangateca.api.platform.SharedGenerations.Region;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Recalcula las unidades vendidas de los últimos 30 días de cada producto y las escribe en la proyección del catálogo
 * (research R2, FR-001). Tras confirmar sube la generación {@code SALES} para que las páginas ordenadas por ventas
 * cacheadas dejen de servirse.
 */
@Service
public class ProductSalesRefreshService {

	/** Ventana fija de ventas recientes. */
	static final Duration WINDOW = Duration.ofDays(30);

	private static final Logger log = LoggerFactory.getLogger(ProductSalesRefreshService.class);

	private final RecentProductSales sales;

	private final ProductMetrics metrics;

	private final SharedGenerations generations;

	private final Clock clock;

	public ProductSalesRefreshService(RecentProductSales sales, ProductMetrics metrics, SharedGenerations generations,
			Clock clock) {
		this.sales = sales;
		this.metrics = metrics;
		this.generations = generations;
		this.clock = clock;
	}

	/** Un recálculo completo: fija las ventas de los productos vendidos y pone 0 al resto. */
	@Transactional
	public void refresh() {
		Instant now = this.clock.instant();
		Map<UUID, Long> units = this.sales.unitsSoldSince(now.minus(WINDOW));
		this.metrics.replaceUnitsSold(units, now);
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCommit() {
				ProductSalesRefreshService.this.generations.invalidate(Region.SALES);
			}
		});
		log.info("Product sales refreshed for {} products", units.size());
	}

}
