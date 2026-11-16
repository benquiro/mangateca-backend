package com.mangateca.api.catalog.scheduling;

import com.mangateca.api.catalog.application.ProductSalesRefreshService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Registra el trabajo de ventas salvo que {@code mangateca.catalog.sales-refresh.enabled=false}. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnBooleanProperty(name = "mangateca.catalog.sales-refresh.enabled", havingValue = true,
		matchIfMissing = true)
class CatalogSchedulingConfiguration {

	@Bean
	ProductSalesRefreshJob productSalesRefreshJob(ProductSalesRefreshService service) {
		return new ProductSalesRefreshJob(service);
	}

}
