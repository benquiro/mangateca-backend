package com.mangateca.api.review.application;

import java.util.UUID;

import com.mangateca.api.platform.SharedGenerations;
import com.mangateca.api.platform.SharedGenerations.Region;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.mangateca.api.catalog.ProductRating;

/**
 * Caché del resumen de calificaciones por producto, con la misma semántica de <em>generaciones</em> que la del
 * catálogo (R3, R4): toda escritura de reseñas confirmada incrementa la generación después del commit; una
 * transacción revertida no incrementa. Se duplica a propósito (~30 líneas): {@code review} no puede depender de
 * {@code platform} ni de {@code catalog.application} (R5).
 */
@Component
public class RatingCache {

	public static final String PRODUCT_RATINGS = "review.product-ratings";

	private final CacheManager cacheManager;

	private final SharedGenerations generations;

	public RatingCache(CacheManager cacheManager) {
		this(cacheManager, SharedGenerations.inMemory());
	}

	@Autowired
	public RatingCache(CacheManager cacheManager, SharedGenerations generations) {
		this.cacheManager = cacheManager;
		this.generations = generations;
		generations.onLocalCacheClear(this::clearLocalCache);
	}

	/** Generación vigente; toda lectura la toma antes de consultar la base de datos. */
	public long generation() {
		return this.generations.current(Region.RATINGS);
	}

	/** Incrementa la generación tras el commit de la transacción activa (o ya, sin transacción). */
	public void invalidateAfterCommit() {
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
				@Override
				public void afterCommit() {
					RatingCache.this.generations.invalidate(Region.RATINGS);
				}
			});
		}
		else {
			this.generations.invalidate(Region.RATINGS);
		}
	}

	/** Resumen guardado del producto bajo {@code generation}, o {@code null} si no está. */
	public @Nullable ProductRating find(long generation, UUID productId) {
		if (generation < 0) {
			return null;
		}
		Cache cache = this.cacheManager.getCache(PRODUCT_RATINGS);
		return (cache != null) ? cache.get(new Key(generation, productId), ProductRating.class) : null;
	}

	/** Guarda el resumen bajo la generación con la que se leyó. Un producto sin reseñas se guarda vacío. */
	public void put(long generation, UUID productId, ProductRating rating) {
		if (generation < 0) {
			return;
		}
		Cache cache = this.cacheManager.getCache(PRODUCT_RATINGS);
		if (cache != null) {
			cache.put(new Key(generation, productId), rating);
		}
	}

	private void clearLocalCache() {
		Cache cache = this.cacheManager.getCache(PRODUCT_RATINGS);
		if (cache != null) {
			cache.clear();
		}
	}

	record Key(long generation, UUID productId) {

	}

}
