package com.mangateca.api.platform.cache;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Configuration;

/**
 * Activa la abstraccion de cache de Spring y valida {@code mangateca.cache.time-to-live}. Ningun modulo importa
 * estos tipos (R5): cada uno registra sus caches en su propio paquete {@code config}.
 */
@Configuration(proxyBeanMethods = false)
@EnableCaching
@EnableConfigurationProperties(CacheProperties.class)
public class CachingConfiguration {

}
