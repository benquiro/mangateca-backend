package com.mangateca.api.catalog.application;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Acceso a las cachés de lectura del catálogo con <em>claves con generación</em> (R3, FR-003, FR-004).
 *
 * <p>
 * Cada clave lleva la generación vigente cuando empezó la lectura. Toda escritura confirmada incrementa la
 * generación después del commit, así que una lectura que empezó antes del cambio guarda su resultado bajo la
 * generación vieja, que ninguna lectura posterior usa. Una transacción revertida no incrementa. Las entradas de
 * generaciones antiguas salen de la caché por tamaño o caducidad.
 */
@Component
public class CatalogCache {

	/** Páginas de productos por criterios, orden, página y tamaño. */
	public static final String PRODUCT_PAGES = "catalog.product-pages";

	public static final String PRODUCT_DETAILS = "catalog.product-details";

	public static final String SERIES_VOLUMES = "catalog.series-volumes";

	public static final String SERIES_DETAILS = "catalog.series-details";

	/** Páginas de géneros, autores, editoriales y series. */
	public static final String CLASSIFICATION_PAGES = "catalog.classification-pages";

	private final CacheManager cacheManager;

	private final AtomicLong generation = new AtomicLong();

	public CatalogCache(CacheManager cacheManager) {
		this.cacheManager = cacheManager;
	}

	/** Generación vigente. Toda lectura la toma <strong>antes</strong> de consultar la base de datos. */
	public long generation() {
		return this.generation.get();
	}

	/**
	 * Marca el catálogo como cambiado. Con una transacción activa, el incremento ocurre tras el commit y se omite si
	 * se revierte; sin transacción, es inmediato. Llamar después de validar, dentro de la transacción de escritura.
	 */
	public void invalidateAfterCommit() {
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
				@Override
				public void afterCommit() {
					CatalogCache.this.generation.incrementAndGet();
				}
			});
		}
		else {
			this.generation.incrementAndGet();
		}
	}

	/**
	 * Devuelve la entrada de {@code request} bajo {@code generation} o la carga con {@code loader} (una sola carga
	 * concurrente por clave). Si el cargador falla, la excepción original sale tal cual y no se guarda nada
	 * (FR-007). Con la caché desactivada ({@code spring.cache.type=none}) siempre carga.
	 */
	public <V> V get(String cacheName, long generation, Object request, Supplier<V> loader) {
		Cache cache = this.cacheManager.getCache(cacheName);
		if (cache == null) {
			return loader.get();
		}
		try {
			V value = cache.get(new CacheKey(generation, request), loader::get);
			return (value != null) ? value : loader.get();
		}
		catch (Cache.ValueRetrievalException ex) {
			throw rethrow(ex.getCause());
		}
	}

	private static RuntimeException rethrow(Throwable cause) {
		if (cause instanceof RuntimeException runtime) {
			return runtime;
		}
		if (cause instanceof Error error) {
			throw error;
		}
		return new IllegalStateException(cause);
	}

	/** Clave de una entrada: generación y petición normalizada, comparadas por valor. */
	record CacheKey(long generation, Object request) {

	}

}
