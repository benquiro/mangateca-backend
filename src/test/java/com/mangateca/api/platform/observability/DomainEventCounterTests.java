package com.mangateca.api.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.mangateca.api.catalog.ProductCreated;

/** Feature 016 US4: los eventos de dominio cuentan solo si su transaccion se confirma. */
class DomainEventCounterTests {

	private final MeterRegistry registry = new SimpleMeterRegistry();

	private final DomainEventCounter counter = new DomainEventCounter(this.registry);

	@AfterEach
	void clearSynchronization() {
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.clearSynchronization();
		}
	}

	private double published() {
		Counter c = this.registry.find("mangateca.events.published").tag("type", "ProductCreated").counter();
		return (c == null) ? 0 : c.count();
	}

	private static ProductCreated event() {
		return new ProductCreated(UUID.randomUUID(), Instant.now());
	}

	@Test
	@DisplayName("Un evento publicado durante la fase afterCommit de otra sincronizacion tambien cuenta")
	void shouldCountEventPublishedDuringAfterCommitPhase() {
		TransactionSynchronizationManager.initSynchronization();
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {

			@Override
			public void afterCommit() {
				DomainEventCounterTests.this.counter.on(event());
			}

		});

		commit();

		assertThat(published()).isEqualTo(1);
	}

	@Test
	@DisplayName("Dentro de una transaccion el evento solo cuenta tras el commit")
	void shouldCountOnlyAfterCommit() {
		TransactionSynchronizationManager.initSynchronization();

		this.counter.on(event());

		assertThat(published()).isZero();
		commit();
		assertThat(published()).isEqualTo(1);
	}

	@Test
	@DisplayName("Un evento publicado en una transaccion revertida no cuenta")
	void shouldNotCountRolledBackTransaction() {
		TransactionSynchronizationManager.initSynchronization();

		this.counter.on(event());
		List<TransactionSynchronization> current = TransactionSynchronizationManager.getSynchronizations();
		TransactionSynchronizationManager.clearSynchronization();
		current.forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

		assertThat(published()).isZero();
	}

	@Test
	@DisplayName("Los objetos que no son eventos de dominio de la aplicacion no cuentan")
	void shouldIgnoreNonDomainEvents() {
		this.counter.on("texto");

		assertThat(this.registry.find("mangateca.events.published").counters()).isEmpty();
	}

	/** Reproduce el orden de Spring: afterCommit sobre una copia de la lista, afterCompletion sobre una nueva. */
	private static void commit() {
		List<TransactionSynchronization> snapshot = List.copyOf(TransactionSynchronizationManager.getSynchronizations());
		snapshot.forEach(TransactionSynchronization::afterCommit);
		List<TransactionSynchronization> current = TransactionSynchronizationManager.getSynchronizations();
		TransactionSynchronizationManager.clearSynchronization();
		current.forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_COMMITTED));
	}

}
