package com.mangateca.api.order.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Locale;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.mangateca.api.order.domain.CancellationReason;
import com.mangateca.api.order.domain.NotificationOutcome;
import com.mangateca.api.order.domain.PaymentAttemptResult;

/** Feature 016 US3: las series de ordenes existen a 0 y solo cuentan lo que se confirma. */
class OrderMetricsTests {

	private MeterRegistry registry;

	private OrderMetrics metrics;

	@BeforeEach
	void setUp() {
		this.registry = new SimpleMeterRegistry();
		this.metrics = new OrderMetrics(this.registry);
	}

	@AfterEach
	void clearSynchronization() {
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.clearSynchronization();
		}
	}

	private double count(String name, String... tags) {
		return this.registry.get(name).tags(tags).counter().count();
	}

	@Test
	@DisplayName("FR-018: al construirse existen con valor 0 la serie de ordenes, cada outcome y cada reason")
	void shouldRegisterEverySeriesAtZero() {
		assertThat(count("mangateca.orders.placed")).isZero();
		for (PaymentAttemptResult result : PaymentAttemptResult.values()) {
			assertThat(count("mangateca.payments", "outcome", result.name().toLowerCase(Locale.ROOT))).isZero();
		}
		for (CancellationReason reason : CancellationReason.values()) {
			assertThat(count("mangateca.orders.cancelled", "reason", reason.name().toLowerCase(Locale.ROOT))).isZero();
		}
		for (NotificationOutcome outcome : NotificationOutcome.values()) {
			assertThat(
					count("mangateca.payments.notifications", "outcome", outcome.name().toLowerCase(Locale.ROOT)))
				.isZero();
		}
		assertThat(count("mangateca.payments.notifications", "outcome", "invalid_signature")).isZero();
	}

	@Test
	@DisplayName("Sin transaccion activa el contador sube al momento")
	void shouldCountImmediatelyWithoutTransaction() {
		this.metrics.orderPlaced();
		this.metrics.payment(PaymentAttemptResult.DECLINED);
		this.metrics.cancelled(CancellationReason.EXPIRED);
		this.metrics.notification(NotificationOutcome.APPLIED);
		this.metrics.invalidNotificationSignature();

		assertThat(count("mangateca.orders.placed")).isEqualTo(1);
		assertThat(count("mangateca.payments", "outcome", "declined")).isEqualTo(1);
		assertThat(count("mangateca.payments", "outcome", "approved")).isZero();
		assertThat(count("mangateca.orders.cancelled", "reason", "expired")).isEqualTo(1);
		assertThat(count("mangateca.payments.notifications", "outcome", "applied")).isEqualTo(1);
		assertThat(count("mangateca.payments.notifications", "outcome", "invalid_signature")).isEqualTo(1);
	}

	@Test
	@DisplayName("Dentro de una transaccion el contador solo sube tras el commit")
	void shouldCountOnlyAfterCommit() {
		TransactionSynchronizationManager.initSynchronization();

		this.metrics.orderPlaced();
		this.metrics.payment(PaymentAttemptResult.APPROVED);
		this.metrics.cancelled(CancellationReason.CUSTOMER);

		assertThat(count("mangateca.orders.placed")).isZero();
		assertThat(count("mangateca.payments", "outcome", "approved")).isZero();
		assertThat(count("mangateca.orders.cancelled", "reason", "customer")).isZero();
		commit();
		assertThat(count("mangateca.orders.placed")).isEqualTo(1);
		assertThat(count("mangateca.payments", "outcome", "approved")).isEqualTo(1);
		assertThat(count("mangateca.orders.cancelled", "reason", "customer")).isEqualTo(1);
	}

	@Test
	@DisplayName("Un incremento hecho durante la fase afterCommit de otra sincronizacion tambien cuenta")
	void shouldCountIncrementMadeDuringAfterCommitPhase() {
		TransactionSynchronizationManager.initSynchronization();
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {

			@Override
			public void afterCommit() {
				OrderMetricsTests.this.metrics.orderPlaced();
			}

		});

		commit();

		assertThat(count("mangateca.orders.placed")).isEqualTo(1);
	}

	/** Reproduce el orden de Spring: afterCommit sobre una copia de la lista, afterCompletion sobre una nueva. */
	private static void commit() {
		List<TransactionSynchronization> snapshot = List.copyOf(TransactionSynchronizationManager.getSynchronizations());
		snapshot.forEach(TransactionSynchronization::afterCommit);
		List<TransactionSynchronization> current = TransactionSynchronizationManager.getSynchronizations();
		TransactionSynchronizationManager.clearSynchronization();
		current.forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_COMMITTED));
	}

	@Test
	@DisplayName("Una transaccion revertida no cuenta")
	void shouldNotCountRolledBackTransaction() {
		TransactionSynchronizationManager.initSynchronization();

		this.metrics.orderPlaced();
		this.metrics.cancelled(CancellationReason.ADMIN);
		TransactionSynchronizationManager.getSynchronizations()
			.forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

		assertThat(count("mangateca.orders.placed")).isZero();
		assertThat(count("mangateca.orders.cancelled", "reason", "admin")).isZero();
	}

}
