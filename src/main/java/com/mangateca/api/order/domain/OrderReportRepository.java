package com.mangateca.api.order.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Consultas nativas de solo lectura para los informes del panel de administración; sin escrituras ni bloqueos
 * (research R4, R6, R7, R11). Una venta es una orden {@code PAID}, {@code SHIPPED} o {@code DELIVERED} fechada por su
 * fila {@code PAID} del historial; nunca se consultan {@code refunds} ni {@code payment_attempts} (research R3).
 */
public interface OrderReportRepository extends Repository<Order, UUID> {

	/**
	 * Ventas agregadas por intervalo. Los límites viajan como un solo literal {@code timestamptz[]} y
	 * {@code width_bucket} asigna cada pago a su intervalo (número base 1); los intervalos sin ventas no aparecen.
	 * El CTE {@code MATERIALIZED} es necesario: sin él PostgreSQL integra la subconsulta y vuelve a convertir el literal
	 * en arreglo por cada fila (2,3 s con 60.000 pagos frente a 70 ms). Usar {@link #salesByBucket}.
	 */
	@Query(nativeQuery = true, value = """
			WITH b AS MATERIALIZED (SELECT CAST(:bounds AS timestamptz[]) AS bounds)
			SELECT CAST(width_bucket(c.changed_at, b.bounds) AS integer) AS bucket,
			       CAST(sum(o.products_subtotal) AS numeric) AS amount,
			       count(*) AS orders,
			       CAST(sum(o.total_quantity) AS bigint) AS units
			FROM orders o
			JOIN order_status_changes c ON c.order_id = o.id AND c.status = 'PAID'
			CROSS JOIN b
			WHERE o.status IN ('PAID', 'SHIPPED', 'DELIVERED')
			  AND c.changed_at >= b.bounds[1]
			  AND c.changed_at < b.bounds[array_length(b.bounds, 1)]
			GROUP BY 1
			ORDER BY 1""")
	List<SalesBucketRow> salesByBucketNative(@Param("bounds") String bounds);

	/** Ventas por intervalo; {@code bounds} son los {@code n + 1} límites de {@code n} intervalos, en orden. */
	default List<SalesBucketRow> salesByBucket(List<Instant> bounds) {
		String literal = bounds.stream().map(Instant::toString).collect(Collectors.joining(",", "{", "}"));
		return salesByBucketNative(literal);
	}

	/** Conteo de las órdenes pendientes por estado ({@code PENDING_PAYMENT} y {@code PAID}); sin fila = 0. */
	@Query(nativeQuery = true, value = """
			SELECT status, count(*) FROM orders
			WHERE status IN ('PENDING_PAYMENT', 'PAID')
			GROUP BY status""")
	List<PendingCountRow> countPendingByStatus();

	/**
	 * Las {@code limit} órdenes pendientes que más esperan: desde el pago si están {@code PAID} y desde la creación si
	 * esperan el pago; a igual instante, por {@code id} (research R7).
	 */
	@Query(nativeQuery = true, value = """
			SELECT o.id, o.status, CAST(o.total AS numeric), o.total_quantity,
			       CASE WHEN o.status = 'PAID' THEN c.changed_at ELSE o.created_at END AS waiting_since
			FROM orders o
			LEFT JOIN order_status_changes c ON c.order_id = o.id AND c.status = 'PAID'
			WHERE o.status IN ('PENDING_PAYMENT', 'PAID')
			ORDER BY waiting_since ASC, o.id ASC
			LIMIT :limit""")
	List<PendingOrderRow> findLongestWaiting(@Param("limit") int limit);

	/**
	 * Ranking de productos del rango {@code [from, to)} por pago vigente: unidades, monto y el último título congelado
	 * (el de la venta más reciente). Orden: unidades, monto y {@code product_id} (research R6).
	 */
	@Query(nativeQuery = true, value = """
			SELECT l.product_id,
			       CAST(sum(l.quantity) AS bigint) AS units,
			       CAST(sum(l.subtotal) AS numeric) AS amount,
			       (array_agg(l.title ORDER BY c.changed_at DESC, o.id DESC))[1] AS last_title
			FROM orders o
			JOIN order_status_changes c ON c.order_id = o.id AND c.status = 'PAID'
			JOIN order_lines l ON l.order_id = o.id
			WHERE o.status IN ('PAID', 'SHIPPED', 'DELIVERED')
			  AND c.changed_at >= :from
			  AND c.changed_at < :to
			GROUP BY l.product_id
			ORDER BY units DESC, amount DESC, l.product_id ASC
			LIMIT :limit""")
	List<BestSellerRow> bestSellers(@Param("from") Instant from, @Param("to") Instant to, @Param("limit") int limit);

	/**
	 * Unidades vendidas por producto desde {@code since}, con el mismo criterio de venta que {@link #bestSellers}: orden
	 * {@code PAID}, {@code SHIPPED} o {@code DELIVERED} fechada por su fila {@code PAID} del historial.
	 */
	@Query(nativeQuery = true, value = """
			SELECT l.product_id, CAST(sum(l.quantity) AS bigint) AS units
			FROM orders o
			JOIN order_status_changes c ON c.order_id = o.id AND c.status = 'PAID'
			JOIN order_lines l ON l.order_id = o.id
			WHERE o.status IN ('PAID', 'SHIPPED', 'DELIVERED')
			  AND c.changed_at >= :since
			GROUP BY l.product_id""")
	List<ProductUnitsRow> unitsSoldSince(@Param("since") Instant since);

}
