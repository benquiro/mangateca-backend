package com.mangateca.api.platform.scheduling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.mangateca.api.cart.scheduling.AbandonedCartCleanupJob;
import com.mangateca.api.identity.scheduling.RefreshTokenCleanupJob;
import com.mangateca.api.order.scheduling.OrderExpirationJob;
import com.mangateca.api.order.scheduling.PaymentIdempotencyCleanupJob;
import com.mangateca.api.order.scheduling.PaymentNotificationCleanupJob;
import com.mangateca.api.platform.observability.EventPublicationCleanupJob;
import com.mangateca.api.platform.observability.EventPublicationResubmissionJob;
import com.mangateca.api.support.TwoInstances;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.aop.support.AopUtils;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Bloqueo distribuido ShedLock entre instancias para todas las tareas programadas (T023, US2-3, FR-015, FR-016, FR-021, SC-005).
 */
class SchedulerLockIT {

	@TempDir
	Path tempDir;

	@Test
	@DisplayName("FR-015/FR-016: todas las tareas llevan proxy, solo una ejecuta a la vez, skipped sube y bloqueo vencido se libera")
	void shouldLockEveryScheduledJobAcrossTwoInstancesAndRespectLockExpiry() throws Exception {
		Map<String, Object> props = Map.of(
				"mangateca.orders.expiration.enabled", "true",
				"mangateca.payments.idempotency.cleanup-enabled", "true",
				"mangateca.payments.notifications.cleanup-enabled", "true",
				"mangateca.identity.refresh-tokens.cleanup-enabled", "true",
				"mangateca.cart.cleanup.enabled", "true",
				"mangateca.observability.events.scheduling.enabled", "true");

		try (TwoInstances two = TwoInstances.launch(this.tempDir, props);
				ExecutorService executor = Executors.newFixedThreadPool(2)) {

			OrderExpirationJob orderA = two.a().getBean(OrderExpirationJob.class);
			OrderExpirationJob orderB = two.b().getBean(OrderExpirationJob.class);
			PaymentIdempotencyCleanupJob idempA = two.a().getBean(PaymentIdempotencyCleanupJob.class);
			PaymentIdempotencyCleanupJob idempB = two.b().getBean(PaymentIdempotencyCleanupJob.class);
			PaymentNotificationCleanupJob notifA = two.a().getBean(PaymentNotificationCleanupJob.class);
			PaymentNotificationCleanupJob notifB = two.b().getBean(PaymentNotificationCleanupJob.class);
			RefreshTokenCleanupJob tokenA = two.a().getBean(RefreshTokenCleanupJob.class);
			RefreshTokenCleanupJob tokenB = two.b().getBean(RefreshTokenCleanupJob.class);
			AbandonedCartCleanupJob cartA = two.a().getBean(AbandonedCartCleanupJob.class);
			AbandonedCartCleanupJob cartB = two.b().getBean(AbandonedCartCleanupJob.class);
			EventPublicationCleanupJob evtCleanA = two.a().getBean(EventPublicationCleanupJob.class);
			EventPublicationCleanupJob evtCleanB = two.b().getBean(EventPublicationCleanupJob.class);
			EventPublicationResubmissionJob evtResubA = two.a().getBean(EventPublicationResubmissionJob.class);
			EventPublicationResubmissionJob evtResubB = two.b().getBean(EventPublicationResubmissionJob.class);

			// Los proxies se aplican incluso a tareas registradas con @Bean
			assertThat(AopUtils.isAopProxy(orderA)).isTrue();
			assertThat(AopUtils.isAopProxy(idempA)).isTrue();
			assertThat(AopUtils.isAopProxy(notifA)).isTrue();
			assertThat(AopUtils.isAopProxy(tokenA)).isTrue();
			assertThat(AopUtils.isAopProxy(cartA)).isTrue();
			assertThat(AopUtils.isAopProxy(evtCleanA)).isTrue();
			assertThat(AopUtils.isAopProxy(evtResubA)).isTrue();

			raceAndAssertOneSkipped(two, executor, "order-expiration", orderA::expireDue, orderB::expireDue);
			raceAndAssertOneSkipped(two, executor, "payment-idempotency-cleanup", idempA::purgeExpired,
					idempB::purgeExpired);
			raceAndAssertOneSkipped(two, executor, "payment-notification-cleanup", notifA::purgeExpired,
					notifB::purgeExpired);
			raceAndAssertOneSkipped(two, executor, "refresh-token-cleanup", tokenA::run, tokenB::run);
			raceAndAssertOneSkipped(two, executor, "abandoned-cart-cleanup", cartA::run, cartB::run);
			raceAndAssertOneSkipped(two, executor, "event-publication-cleanup", evtCleanA::run, evtCleanB::run);
			raceAndAssertOneSkipped(two, executor, "event-publication-resubmission", evtResubA::run, evtResubB::run);

			// Un bloqueo abandonado en shedlock impide ejecutar hasta que vence lock_until
			JdbcTemplate jdbc = two.a().getBean(JdbcTemplate.class);
			jdbc.update("""
					INSERT INTO shedlock (name, lock_until, locked_at, locked_by)
					VALUES ('order-expiration', timezone('utc', CURRENT_TIMESTAMP) + interval '1 second', timezone('utc', CURRENT_TIMESTAMP), 'dead-instance')
					ON CONFLICT (name) DO UPDATE
					SET lock_until = EXCLUDED.lock_until, locked_at = EXCLUDED.locked_at, locked_by = EXCLUDED.locked_by
					""");

			double skippedBefore = totalSkipped(two, "order-expiration");
			orderA.expireDue();
			assertThat(totalSkipped(two, "order-expiration")).isEqualTo(skippedBefore + 1.0);
			assertThat(jdbc.queryForObject("SELECT locked_by FROM shedlock WHERE name = 'order-expiration'", String.class))
				.isEqualTo("dead-instance");

			await().atMost(Duration.ofSeconds(5)).pollInterval(Duration.ofMillis(200)).untilAsserted(() -> {
				orderA.expireDue();
				String holder = jdbc.queryForObject("SELECT locked_by FROM shedlock WHERE name = 'order-expiration'",
						String.class);
				assertThat(holder).isNotEqualTo("dead-instance");
			});
		}
	}

	private static void raceAndAssertOneSkipped(TwoInstances two, ExecutorService executor, String lockName,
			Runnable taskA, Runnable taskB) throws Exception {
		double before = totalSkipped(two, lockName);
		CyclicBarrier barrier = new CyclicBarrier(2);
		Future<?> fA = executor.submit((Callable<Void>) () -> {
			barrier.await();
			taskA.run();
			return null;
		});
		Future<?> fB = executor.submit((Callable<Void>) () -> {
			barrier.await();
			taskB.run();
			return null;
		});
		fA.get();
		fB.get();

		double after = totalSkipped(two, lockName);
		assertThat(after - before).as("skipped para %s", lockName).isGreaterThanOrEqualTo(1.0);
		JdbcTemplate jdbc = two.a().getBean(JdbcTemplate.class);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM shedlock WHERE name = ?", Integer.class, lockName))
			.isEqualTo(1);
	}

	private static double totalSkipped(TwoInstances two, String taskName) {
		return countFor(two.a().getBean(MeterRegistry.class), taskName)
				+ countFor(two.b().getBean(MeterRegistry.class), taskName);
	}

	private static double countFor(MeterRegistry registry, String taskName) {
		var counter = registry.find("mangateca.scheduler.skipped").tag("task", taskName).counter();
		return (counter != null) ? counter.count() : 0.0;
	}

}
