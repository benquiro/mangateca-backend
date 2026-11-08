package com.mangateca.api.inventory.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Propiedades {@code mangateca.inventory.*}. */
@ConfigurationProperties("mangateca.inventory")
public record InventoryProperties(@DefaultValue("5") int lowStockThreshold) {

	public InventoryProperties {
		if (lowStockThreshold < 0) {
			throw new IllegalArgumentException("mangateca.inventory.low-stock-threshold debe ser mayor o igual que 0");
		}
	}

}
