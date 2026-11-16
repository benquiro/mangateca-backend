package com.mangateca.api.catalog.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

/**
 * Proyección del catálogo para ordenar y filtrar (research R1). Solo lectura desde {@code catalog}: cada módulo dueño
 * del dato escribe su columna por {@link ProductMetricRepository}.
 */
@Entity
@Table(name = "product_metrics")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProductMetric {

	@Id
	@Column(name = "product_id")
	private UUID productId;

	@Column(name = "in_stock", nullable = false)
	private boolean inStock;

	@Column(name = "stock_quantity", nullable = false)
	private int stockQuantity;

	@Column(name = "units_sold_30d", nullable = false)
	private int unitsSold30d;

	@Column(name = "sales_refreshed_at")
	@Nullable
	private Instant salesRefreshedAt;

	@Column(name = "rating_count", nullable = false)
	private int ratingCount;

	@Column(name = "rating_sum", nullable = false)
	private int ratingSum;

}
