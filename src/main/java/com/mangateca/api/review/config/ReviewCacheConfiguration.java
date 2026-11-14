package com.mangateca.api.review.config;

import java.time.Duration;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.cache.autoconfigure.CacheManagerCustomizer;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.mangateca.api.review.application.RatingCache;

/**
 * Registra la caché de calificaciones por producto (R4, R6). Vive en {@code review} porque es quien implementa el
 * puerto {@code catalog.ProductRatings} y quien sabe cuándo cambian sus datos.
 */
@Configuration(proxyBeanMethods = false)
class ReviewCacheConfiguration {

	@Bean
	CacheManagerCustomizer<CaffeineCacheManager> reviewCacheCustomizer(
			@Value("${mangateca.cache.time-to-live}") Duration timeToLive) {
		return (CaffeineCacheManager manager) -> manager.registerCustomCache(RatingCache.PRODUCT_RATINGS,
				Caffeine.newBuilder().maximumSize(20_000).expireAfterWrite(timeToLive).recordStats().build());
	}

}
