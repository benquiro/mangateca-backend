package com.mangateca.api.catalog.config;

import java.time.Duration;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.cache.autoconfigure.CacheManagerCustomizer;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.mangateca.api.catalog.application.CatalogCache;

/**
 * Registra las cachés del catálogo en el {@link CaffeineCacheManager} que autoconfigura Spring Boot (R6). Cada
 * módulo registra las suyas en su paquete {@code config}: {@code catalog} no importa nada de {@code review} ni de
 * {@code platform.cache} (R5). Con {@code spring.cache.type=none} el personalizador no se aplica y Boot usa un
 * {@code NoOpCacheManager}.
 *
 * <p>
 * Los tamaños son fijos (nadie los pide configurables, Principio VII); la caducidad máxima por entrada sale de
 * {@code mangateca.cache.time-to-live}. Todas registran estadísticas: Boot las publica como métricas (FR-019).
 */
@Configuration(proxyBeanMethods = false)
class CatalogCacheConfiguration {

	@Bean
	CacheManagerCustomizer<CaffeineCacheManager> catalogCacheCustomizer(
			@Value("${mangateca.cache.time-to-live}") Duration timeToLive) {
		return (CaffeineCacheManager manager) -> {
			register(manager, CatalogCache.PRODUCT_PAGES, 2_000, timeToLive);
			register(manager, CatalogCache.PRODUCT_DETAILS, 10_000, timeToLive);
			register(manager, CatalogCache.SERIES_VOLUMES, 2_000, timeToLive);
			register(manager, CatalogCache.SERIES_DETAILS, 2_000, timeToLive);
			register(manager, CatalogCache.CLASSIFICATION_PAGES, 500, timeToLive);
			register(manager, CatalogCache.PRODUCT_FACETS, 1_000, timeToLive);
			register(manager, CatalogCache.CLASSIFICATION_PROFILES, 2_000, timeToLive);
			register(manager, CatalogCache.RELATED_PRODUCTS, 5_000, timeToLive);
			register(manager, CatalogCache.COLLECTIONS, 500, timeToLive);
		};
	}

	private static void register(CaffeineCacheManager manager, String name, long maximumSize, Duration timeToLive) {
		manager.registerCustomCache(name,
				Caffeine.newBuilder().maximumSize(maximumSize).expireAfterWrite(timeToLive).recordStats().build());
	}

}
