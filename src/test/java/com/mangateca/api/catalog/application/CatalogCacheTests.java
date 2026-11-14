package com.mangateca.api.catalog.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

/** Generaciones de la caché del catálogo: commit, rollback, sin transacción y lectura concurrente con un cambio. */
class CatalogCacheTests {

	private static final String CACHE = CatalogCache.PRODUCT_PAGES;

	private final CatalogCache cache = new CatalogCache(new ConcurrentMapCacheManager(CACHE));

	@AfterEach
	void clearSynchronization() {
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.clearSynchronization();
		}
	}

	@Test
	void shouldIncrementGenerationImmediatelyWithoutTransaction() {
		assertThat(this.cache.generation()).isZero();

		this.cache.invalidateAfterCommit();

		assertThat(this.cache.generation()).isEqualTo(1);
	}

	@Test
	void shouldIncrementGenerationOnlyAfterCommit() {
		TransactionSynchronizationManager.initSynchronization();

		this.cache.invalidateAfterCommit();
		assertThat(this.cache.generation()).isZero();

		TransactionSynchronizationUtils.triggerAfterCommit();
		assertThat(this.cache.generation()).isEqualTo(1);
	}

	@Test
	void shouldNotIncrementGenerationWhenTransactionRollsBack() {
		TransactionSynchronizationManager.initSynchronization();

		this.cache.invalidateAfterCommit();
		TransactionSynchronizationUtils.triggerAfterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);

		assertThat(this.cache.generation()).isZero();
	}

	@Test
	void shouldNotServeStaleValueWhenChangeHappensDuringALoad() {
		AtomicInteger loads = new AtomicInteger();
		long generation = this.cache.generation();

		// La carga ya tomó la generación 0 y, mientras corre, otra petición confirma un cambio.
		String stale = this.cache.get(CACHE, generation, "page-0", () -> {
			this.cache.invalidateAfterCommit();
			loads.incrementAndGet();
			return "before-change";
		});

		assertThat(stale).isEqualTo("before-change");
		// La lectura siguiente toma la generación 1: no ve la entrada vieja y vuelve a cargar.
		String fresh = this.cache.get(CACHE, this.cache.generation(), "page-0", () -> {
			loads.incrementAndGet();
			return "after-change";
		});
		assertThat(fresh).isEqualTo("after-change");
		assertThat(loads).hasValue(2);
		// Sin cambios, la misma generación reutiliza la entrada.
		assertThat(this.cache.get(CACHE, this.cache.generation(), "page-0", () -> "never")).isEqualTo("after-change");
	}

	@Test
	void shouldRethrowOriginalExceptionAndStoreNothing() {
		AtomicInteger loads = new AtomicInteger();

		assertThatThrownBy(() -> this.cache.get(CACHE, 0, "missing", () -> {
			loads.incrementAndGet();
			throw new IllegalStateException("not found");
		})).isExactlyInstanceOf(IllegalStateException.class).hasMessage("not found");

		assertThat(this.cache.get(CACHE, 0, "missing", () -> {
			loads.incrementAndGet();
			return "loaded";
		})).isEqualTo("loaded");
		assertThat(loads).hasValue(2);
	}

}
