package com.mangateca.api.catalog;

import com.mangateca.api.catalog.domain.ProductMetricRepository;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fachada pública del módulo {@code catalog}: los módulos dueños del dato (inventario, reseñas, pedidos) escriben su
 * columna de la proyección {@code product_metrics} (research R1). Cada método toca solo su columna y corre dentro de
 * la transacción de quien llama ({@code MANDATORY}), así que un rollback del llamador deshace también la métrica.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class ProductMetrics {

	private final ProductMetricRepository repository;

	public ProductMetrics(ProductMetricRepository repository) {
		this.repository = repository;
	}

	/** Marca si el producto tiene stock ({@code quantity > 0}). */
	public void updateInStock(UUID productId, boolean inStock) {
		repository.upsertInStock(productId, inStock);
	}

	/** Actualiza tanto el indicador de stock como la cantidad disponible en bodega. */
	public void updateStock(UUID productId, int quantity) {
		if (quantity < 0) {
			throw new IllegalArgumentException("la cantidad en stock no puede ser negativa");
		}
		repository.upsertStock(productId, quantity > 0, quantity);
	}

	/** Reemplaza el agregado de valoraciones visibles; {@code sum} no puede superar {@code 5 * count}. */
	public void updateRating(UUID productId, int count, int sum) {
		if (count < 0 || sum < 0 || sum > 5L * count) {
			throw new IllegalArgumentException("agregado de valoraciones no válido");
		}
		repository.upsertRating(productId, count, sum);
	}

	/**
	 * Fija las unidades vendidas de los productos devueltos y pone 0 en el resto, en una sola transacción.
	 */
	public void replaceUnitsSold(Map<UUID, Long> units, Instant refreshedAt) {
		units.forEach((productId, sold) -> repository.upsertUnitsSold(productId, Math.toIntExact(sold), refreshedAt));
		if (units.isEmpty()) {
			repository.resetAllUnitsSold(refreshedAt);
		}
		else {
			repository.resetUnitsSoldExcept(units.keySet(), refreshedAt);
		}
	}

}
