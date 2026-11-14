package com.mangateca.api.review.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

import com.mangateca.api.catalog.ProductRating;

/** Generaciones de la caché de calificaciones: commit, rollback, sin transacción y lectura concurrente con un cambio. */
class RatingCacheTests {

	private final RatingCache cache = new RatingCache(new ConcurrentMapCacheManager(RatingCache.PRODUCT_RATINGS));

	private final UUID productId = UUID.randomUUID();

	@AfterEach
	void clearSynchronization() {
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.clearSynchronization();
		}
	}

	@Test
	void shouldIncrementGenerationImmediatelyWithoutTransaction() {
		this.cache.invalidateAfterCommit();

		assertThat(this.cache.generation()).isEqualTo(1);
	}

	@Test
	void shouldIncrementGenerationOnlyAfterCommitAndNeverOnRollback() {
		TransactionSynchronizationManager.initSynchronization();
		this.cache.invalidateAfterCommit();
		assertThat(this.cache.generation()).isZero();
		TransactionSynchronizationUtils.triggerAfterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
		assertThat(this.cache.generation()).isZero();
		TransactionSynchronizationManager.clearSynchronization();

		TransactionSynchronizationManager.initSynchronization();
		this.cache.invalidateAfterCommit();
		TransactionSynchronizationUtils.triggerAfterCommit();
		assertThat(this.cache.generation()).isEqualTo(1);
	}

	@Test
	void shouldNotServeRatingStoredUnderAnOlderGeneration() {
		long generation = this.cache.generation();
		// Una lectura tomó la generación 0; mientras carga, se confirma una reseña y la generación pasa a 1.
		this.cache.invalidateAfterCommit();
		this.cache.put(generation, this.productId, ProductRating.empty());

		assertThat(this.cache.find(generation, this.productId)).isNotNull();
		assertThat(this.cache.find(this.cache.generation(), this.productId)).isNull();
	}

}
