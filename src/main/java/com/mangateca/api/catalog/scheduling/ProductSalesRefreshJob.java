package com.mangateca.api.catalog.scheduling;

import com.mangateca.api.catalog.application.ProductSalesRefreshService;
import java.util.UUID;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Trabajo horario que refresca las ventas de 30 días de la proyección del catálogo (research R2). Sin
 * {@code @Component}: solo se registra cuando {@link CatalogSchedulingConfiguration} habilita la programación.
 */
public class ProductSalesRefreshJob {

	private static final String REQUEST_ID_KEY = "requestId";

	private final ProductSalesRefreshService service;

	public ProductSalesRefreshJob(ProductSalesRefreshService service) {
		this.service = service;
	}

	@Scheduled(cron = "${mangateca.catalog.sales-refresh.cron:0 5 * * * *}")
	@SchedulerLock(name = "catalog-sales-refresh", lockAtMostFor = "PT30M", lockAtLeastFor = "PT1M")
	public void run() {
		String previous = MDC.get(REQUEST_ID_KEY);
		boolean added = previous == null || previous.isBlank();
		if (added) {
			MDC.put(REQUEST_ID_KEY, UUID.randomUUID().toString());
		}
		try {
			this.service.refresh();
		}
		finally {
			if (added) {
				MDC.remove(REQUEST_ID_KEY);
			}
		}
	}

}
