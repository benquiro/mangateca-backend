# ADR-009: Caché del catálogo con Caffeine

- **Estado**: Aceptado (feature 025)
- **Fecha**: 2026-11-13

## Contexto y problema

La feature 025 (`specs/025-catalog-caching-performance`) pide servir desde caché las lecturas
públicas del catálogo con un **tamaño máximo**, que descarte primero lo menos usado, y con una
**caducidad máxima por entrada** (FR-009). También pide métricas de aciertos, fallos, descartes y
tamaño con dimensiones finitas (FR-019, FR-020) y poder desactivar la caché por configuración
(FR-010b). La Constitución (III) exige un ADR para toda dependencia externa nueva y que se prioricen
las capacidades nativas.

## Alternativas consideradas

- **`ConcurrentMapCacheManager`** (Spring, sin dependencia): no limita el tamaño ni caduca entradas.
  Incumple FR-009. Descartado.
- **Mapa LRU propio** (`LinkedHashMap` con `removeEldestEntry`): habría que implementar caducidad,
  concurrencia segura, carga atómica por clave y métricas. Más código propio y más riesgo que una
  dependencia gestionada por Boot. Descartado.
- **Redis u otra caché externa**: un servicio más que desplegar, asegurar y operar para una sola
  instancia; cada acierto paga un viaje de red. Descartado mientras haya una sola instancia.
- **Cache2k / Ehcache (JCache)**: también los soporta Boot, pero Caffeine es el proveedor en memoria
  de referencia de Spring y tiene métricas de Micrometer nativas. Sin ventaja para este caso.

## Decisión

1. **`org.springframework.boot:spring-boot-starter-cache`** (abstracción de caché de Spring y su
   autoconfiguración en Boot 4).
2. **`com.github.ben-manes.caffeine:caffeine`**, versión gestionada por el BOM de Spring Boot 4.1.x.
   Licencia Apache 2.0, mantenimiento activo, compatible con Java 25.
3. Cada módulo registra sus cachés con un `CacheManagerCustomizer<CaffeineCacheManager>`, con tamaño
   máximo propio, `expireAfterWrite` = `mangateca.cache.time-to-live` (10 min por defecto) y
   `recordStats()`. Boot publica `cache.gets`, `cache.puts`, `cache.evictions` y `cache.size`,
   etiquetadas solo con el nombre de la caché y del gestor.
4. `spring.cache.type=none` desactiva la caché (Boot usa `NoOpCacheManager`).
5. Se guardan solo records inmutables, nunca entidades, y la frescura no depende de la caducidad: las
   claves llevan una generación que se incrementa tras el commit de cada escritura (research R3).

## Consecuencias

- Las entradas siguen en la memoria Caffeine de cada instancia para lecturas rápidas; en feature 032
  ([ADR-016](ADR-016-multi-instance-coordination.md)), `CatalogCache` y `RatingCache` leen la generación
  compartida desde Redis mediante `SharedGenerations` (`mangateca:cache:generation:catalog` y
  `mangateca:cache:generation:ratings`), de modo que cualquier escritura invalida de inmediato la vista de
  todas las instancias. Si Redis cae, cada instancia degrada leyendo desde la base de datos.
- El escaneo de dependencias (ADR-008) incluye Caffeine.
