package com.mangateca.api.order.application.reporting;

import com.mangateca.api.catalog.CatalogProducts;
import com.mangateca.api.catalog.Money;
import com.mangateca.api.catalog.ProductSnapshot;
import com.mangateca.api.order.application.query.OrderSearchCriteria;
import com.mangateca.api.order.domain.BestSellerRow;
import com.mangateca.api.order.domain.OrderReportRepository;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.domain.PendingCountRow;
import com.mangateca.api.order.domain.SalesGrouping;
import com.mangateca.api.order.domain.SalesSeries;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Informes de ventas, más vendidos y órdenes pendientes para el administrador (US1-US3). Cada informe lee en una
 * transacción de solo lectura con aislamiento {@code REPEATABLE_READ} para que todas sus consultas vean la misma
 * instantánea; sin caché ni escrituras (FR-002, FR-017; research R9).
 */
@Service
@PreAuthorize("hasRole('ADMIN')")
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class OrderReportService {

	/** Máximo de días del período de más vendidos (FR-010). */
	private static final int BEST_SELLERS_MAX_DAYS = 1096;

	private final OrderReportRepository reportRepository;

	private final CatalogProducts catalogProducts;

	private final Clock clock;

	public OrderReportService(OrderReportRepository reportRepository, CatalogProducts catalogProducts, Clock clock) {
		this.reportRepository = reportRepository;
		this.catalogProducts = catalogProducts;
		this.clock = clock;
	}

	/**
	 * Ventas del período agrupadas por día, semana o mes (por defecto {@code DAY}). Período inválido →
	 * {@link InvalidReportPeriodException}.
	 */
	public SalesSeries sales(@Nullable LocalDate from, @Nullable LocalDate to, @Nullable SalesGrouping groupBy) {
		SalesGrouping grouping = groupBy != null ? groupBy : SalesGrouping.DAY;
		ReportPeriod period = ReportPeriod.resolve(from, to, today(), grouping.maxDays(), " con groupBy=" + grouping);
		List<Instant> bounds = SalesSeries.boundaries(period.from(), period.to(), grouping,
				OrderSearchCriteria.STORE_ZONE);
		return SalesSeries.of(period.from(), period.to(), grouping, reportRepository.salesByBucket(bounds));
	}

	/**
	 * Ranking de los {@code limit} productos más vendidos del período, con el título vigente del catálogo y, si el
	 * producto ya no existe, el último título congelado en una venta del rango. Período inválido →
	 * {@link InvalidReportPeriodException}.
	 */
	public BestSellersReport bestSellers(@Nullable LocalDate from, @Nullable LocalDate to, int limit) {
		ReportPeriod period = ReportPeriod.resolve(from, to, today(), BEST_SELLERS_MAX_DAYS, "");
		List<BestSellerRow> rows = reportRepository.bestSellers(period.startInclusive(), period.endExclusive(), limit);
		Map<UUID, ProductSnapshot> current = catalogProducts.findAllById(rows.stream().map(BestSellerRow::productId).toList())
			.stream()
			.collect(Collectors.toMap(ProductSnapshot::id, Function.identity()));
		List<BestSeller> items = rows.stream()
			.map(row -> {
				ProductSnapshot product = current.get(row.productId());
				return new BestSeller(row.productId(), product != null ? product.title() : row.lastTitle(), row.units(),
						Money.nonNegative(row.amount()), product != null ? product.coverUrl() : null);
			})
			.toList();
		return new BestSellersReport(period, items);
	}

	/** Conteos de {@code PAID} y {@code PENDING_PAYMENT} y las {@value PendingOrdersSummary#MAX_ORDERS} que más esperan. */
	public PendingOrdersSummary pendingOrders() {
		long paid = 0;
		long pendingPayment = 0;
		for (PendingCountRow row : reportRepository.countPendingByStatus()) {
			switch (OrderStatus.valueOf(row.status())) {
				case PAID -> paid = row.count();
				case PENDING_PAYMENT -> pendingPayment = row.count();
				default -> throw new IllegalStateException("estado no pendiente: " + row.status());
			}
		}
		List<PendingOrder> orders = reportRepository.findLongestWaiting(PendingOrdersSummary.MAX_ORDERS)
			.stream()
			.map(row -> new PendingOrder(row.id(), OrderStatus.valueOf(row.status()), Money.nonNegative(row.total()),
					row.totalQuantity(), row.waitingSince()))
			.toList();
		return new PendingOrdersSummary(paid, pendingPayment, paid + pendingPayment, orders);
	}

	/** Hoy en la zona de la tienda, según el reloj inyectado. */
	private LocalDate today() {
		return LocalDate.ofInstant(clock.instant(), OrderSearchCriteria.STORE_ZONE);
	}

}
