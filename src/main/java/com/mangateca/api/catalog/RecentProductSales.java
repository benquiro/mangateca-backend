package com.mangateca.api.catalog;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Puerto de lectura de las ventas recientes por producto. Lo implementa el módulo {@code order}; {@code catalog} lo
 * consume sin depender de él (research R2). Única interfaz nueva de la feature: frontera de módulo.
 */
public interface RecentProductSales {

	/**
	 * Unidades vendidas por producto en pedidos pagados ({@code PAID}, {@code SHIPPED} o {@code DELIVERED}) cuyo pago
	 * ocurrió desde {@code since} (inclusive). Un producto sin ventas no aparece en el mapa.
	 */
	Map<UUID, Long> unitsSoldSince(Instant since);

}
