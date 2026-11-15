package com.mangateca.api.order.application.lifecycle;

import com.mangateca.api.inventory.InventoryReservations;
import com.mangateca.api.order.application.OrderMetrics;
import com.mangateca.api.order.domain.CancellationReason;
import com.mangateca.api.order.domain.Order;
import com.mangateca.api.order.domain.OrderRepository;
import com.mangateca.api.order.domain.PaymentAttemptRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Expira las órdenes impagas con el plazo vencido y limpia intentos {@code REQUESTED} huérfanos (US5, H09, research R7).
 * Sin {@code @PreAuthorize} ni ruta HTTP: solo la invoca el job programado. Cada orden expira en su propia transacción y
 * bloqueada ({@code FOR UPDATE}), así que un pago o una cancelación concurrentes se serializan con ella y el stock se
 * libera una sola vez (FR-015, FR-017).
 */
@Service
public class OrderExpirationService {

	static final int BATCH_SIZE = 100;

	static final Duration STALE_REQUESTED_AGE = Duration.ofMinutes(5);

	private static final Logger log = LoggerFactory.getLogger(OrderExpirationService.class);

	private final OrderRepository orderRepository;

	private final PaymentAttemptRepository paymentAttemptRepository;

	private final InventoryReservations inventoryReservations;

	private final TransactionTemplate transaction;

	private final Clock clock;

	private final OrderMetrics metrics;

	public OrderExpirationService(OrderRepository orderRepository, PaymentAttemptRepository paymentAttemptRepository,
			InventoryReservations inventoryReservations, PlatformTransactionManager transactionManager, Clock clock,
			OrderMetrics metrics) {
		this.orderRepository = orderRepository;
		this.paymentAttemptRepository = paymentAttemptRepository;
		this.inventoryReservations = inventoryReservations;
		this.transaction = new TransactionTemplate(transactionManager);
		this.clock = clock;
		this.metrics = metrics;
	}

	/**
	 * Purga intentos {@code REQUESTED} huérfanos anteriores al umbral de recuperación y expira, por lotes de
	 * {@value #BATCH_SIZE}, todas las órdenes pendientes cuyo plazo venció.
	 * @return cuántas órdenes expiró
	 */
	public int expireDue() {
		cleanStaleRequestedAttempts();
		int total = 0;
		List<UUID> batch;
		do {
			batch = orderRepository.findExpiredIds(clock.instant(), Limit.of(BATCH_SIZE));
			int expiredInBatch = 0;
			for (UUID id : batch) {
				if (expire(id)) {
					expiredInBatch++;
				}
			}
			total += expiredInBatch;
			if (expiredInBatch == 0) {
				break;
			}
		}
		while (batch.size() == BATCH_SIZE);
		return total;
	}

	private void cleanStaleRequestedAttempts() {
		Instant cutoff = clock.instant().minus(STALE_REQUESTED_AGE);
		int deleted;
		do {
			Integer count = transaction.execute(status -> paymentAttemptRepository.deleteStaleRequestedBefore(cutoff, BATCH_SIZE));
			deleted = count == null ? 0 : count;
		}
		while (deleted == BATCH_SIZE);
	}

	private boolean expire(UUID orderId) {
		try {
			return Boolean.TRUE.equals(transaction.execute(status -> {
				Order order = orderRepository.findForUpdate(orderId).orElse(null);
				Instant now = clock.instant();
				if (order == null || !order.isPaymentOverdue(now)) {
					return false;
				}
				order.cancel(CancellationReason.EXPIRED, now);
				inventoryReservations.release(order.getId(), order.quantitiesByProduct());
				metrics.cancelled(CancellationReason.EXPIRED);
				return true;
			}));
		}
		catch (RuntimeException ex) {
			log.error("No se pudo expirar la orden {} ({})", orderId, ex.getClass().getSimpleName());
			return false;
		}
	}

}
