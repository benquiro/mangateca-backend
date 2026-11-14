# Implementation Plan: Performance & Caching del catálogo

**Branch**: `025-catalog-caching-performance` | **Date**: 2026-11-13 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/025-catalog-caching-performance/spec.md`

**Constitución de referencia**: v6.0.0

## Summary

Las lecturas públicas del catálogo se sirven desde una caché en memoria acotada, sin que un visitante
vea nunca un dato que ya cambió. Una prueba de carga repetible mide la navegación y la compra con 100
visitantes concurrentes, y una revisión de índices documentada ajusta el esquema a las consultas
reales.

Decisiones clave (detalle en [research.md](research.md)):

1. **Caché**: abstracción de Spring + Caffeine (ADR-009), seis cachés con tamaño máximo y caducidad
   de 10 minutos; `spring.cache.type=none` la desactiva (R1, R6, R7).
2. **Sin transacción en los aciertos**: fachada no transaccional `CatalogReads` que guarda records de
   vista y delega en los servicios de consulta actuales al fallar (R2).
3. **Frescura inmediata sin carreras**: claves con generación incrementada tras el commit de cada
   escritura; una transacción revertida no invalida (R3).
4. **Calificaciones aparte**: caché por producto dentro de `review`, invalidada por sus propias
   escrituras; `catalog` sigue sin depender de `review` (R4).
5. **Prueba de carga**: Gatling (ADR-010), bajo demanda, entorno propio en `load-test/` con 10.000
   productos y 2.000 clientes, límite de peticiones elevado solo ahí (R8–R10).
6. **Índices**: revisión con `pg_stat_statements` y `EXPLAIN`, cambios en `V15__index_review.sql` y
   resultado en `docs/performance.md` (R11).

## Technical Context

**Language/Version**: Java 25 (LTS), `--release 25`

**Primary Dependencies**: Spring Boot 4.1.2 (MVC, Data JPA, Security 7, Actuator con Micrometer
Prometheus), Spring Modulith 2.1.2, MapStruct, springdoc-openapi. **Nuevas**:
`spring-boot-starter-cache` + `com.github.ben-manes.caffeine:caffeine` (versión del BOM de Boot,
ADR-009); `io.gatling.highcharts:gatling-charts-highcharts` (scope `test`) + `io.gatling:gatling-maven-plugin`
sin ejecuciones enlazadas (ADR-010).

**Storage**: PostgreSQL 18. Migración nueva `V15__index_review.sql` (solo índices; contenido
decidido por la revisión, R11). Semilla V1–V8 intacta. Base de carga separada en
`load-test/compose.yaml` (tmpfs, `pg_stat_statements`).

**Testing**: JUnit 5 + AssertJ; `@SpringBootTest` + Testcontainers `@ServiceConnection`;
`TestSecurityConfiguration.TestTokens`. Caché desactivada en `application-test.yaml`; los IT de caché
la activan. Gatling solo para la prueba de carga, fuera de `verify`.

**Target Platform**: servidor Linux / contenedor OCI, **una instancia** (supuesto de la spec).

**Project Type**: web-service (monolito modular).

**Performance Goals**: SC-001 (navegación p95 < 300 ms, p99 < 800 ms con 100 concurrentes, 10 min),
SC-003 (acierto ≥ 80 %, p95 < 50 ms en lecturas repetidas), SC-004 (≥ 70 % menos consultas, ≥ 50 %
menos p95 frente a la referencia), SC-008 (compra p95 < 1 s), SC-006 (sin caché, objetivo de 003).

**Constraints**: contrato HTTP idéntico (OpenAPI sin cambios); frescura en la lectura siguiente
(FR-003); disponibilidad de stock, rutas autenticadas y lecturas de otros módulos nunca desde caché
(FR-008); límite de peticiones por defecto intacto (FR-011); métricas sin PII ni identificadores
(FR-020).

**Scale/Scope**: 0 rutas nuevas; 1 fachada, 1 clase de caché y 1 configuración en `catalog`; 1
clase de caché, 1 componente de consulta y 1 configuración en `review`; 2 clases en `platform.cache`; 3 controladores y 1 mapper adaptados; 1 migración de índices;
1 simulación Gatling; 3 scripts SQL de carga y 1 script de ejecución (`run.sh`); 2 ADR; 1 documento nuevo (`docs/performance.md`).

No quedan «NEEDS CLARIFICATION»: la spec tiene 6 clarificaciones y research.md (R1–R14) fija la
caducidad (10 min), la librería de caché (Caffeine) y la herramienta de carga (Gatling).

## Constitution Check

*GATE: pasar antes de Phase 0. Re-evaluado tras Phase 1. Constitución v6.0.0.*

| # | Regla | Cómo se cumple | Estado |
|---|-------|----------------|--------|
| I | Monolito modular; sin capas globales | Clases nuevas dentro de `catalog.{application,config}`, `review.{application,config}` y `platform.cache` (solo configuración, sin API consumida); sin paquetes globales | ✅ |
| I | Límites verificados con Modulith | Sin dependencias nuevas entre módulos; `review` → `catalog` ya existe; `catalog` no conoce `review` (R4, R5); `ModularityTests` | ✅ |
| I | Solo API pública entre módulos | `catalog` sigue leyendo calificaciones por el puerto `ProductRatings`; la caché de `review` es interna | ✅ |
| II | Invariantes en el dominio | Sin cambios de dominio; vistas inmutables con `List.copyOf`; generación solo crece | ✅ |
| III | Dependencia nueva con ADR; nativo primero | ADR-009 (Caffeine: `ConcurrentMapCacheManager` nativo descartado por no acotar, R1); ADR-010 (Gatling: arnés propio descartado, R8). Versiones estables; Caffeine gestionada por el BOM de Boot | ✅ |
| III | Records para DTO, vistas y claves | `ProductCard`, `ProductDetails`, `SeriesView`, `NamedView`, `CatalogPage`, claves de caché | ✅ |
| IV | Flyway versionado; aplicadas intactas | `V15__index_review.sql` nueva; V1–V14 sin cambios | ✅ |
| IV | `ddl-auto=validate`, `open-in-view=false` | Sin cambios; las vistas se construyen con las entidades ya cargadas por consultas con `fetch join` | ✅ |
| IV | Sin N+1 | Consultas actuales sin cambios; calificaciones faltantes en una consulta por lote | ✅ |
| IV | `@Transactional` en aplicación, `readOnly` en consultas | Los servicios de consulta conservan `readOnly`; `RatingCounts` nuevo `readOnly`; las fachadas de caché son no transaccionales a propósito (R2) y no escriben | ✅ |
| IV | DTO + MapStruct; entidades fuera de HTTP | Mapper de vistas en `catalog.application`; `CatalogMapper` web mapea vista + calificación → respuesta | ✅ |
| IV | Rutas, errores, paginación | Sin cambios; errores no se guardan (FR-007) | ✅ |
| IV | JSpecify | Paquetes ya `@NullMarked`; campos opcionales de vistas `@Nullable` | ✅ |
| V | Deny-by-default, acceso anónimo | Sin rutas ni cadenas nuevas; la caché no depende del usuario (FR-006) | ✅ |
| V | Credencial del recolector | Métricas de caché bajo `/actuator/prometheus` existente | ✅ |
| VI | Tests obligatorios | (1) `ModularityTests` + arranque; (3) seguridad sin cambios, `CatalogCacheIT` comprueba que anónimo y autenticado reciben lo mismo; (4) flujos felices existentes intactos. Frescura (FR-010a) en `CatalogCacheIT` y `ProductRatingsCacheIT` | ✅ |
| VI | Testcontainers; mocks solo en I/O | IT con PostgreSQL real; los `@WebMvcTest` de catálogo mockean `CatalogReads` (capa de aplicación del módulo) | ✅ |
| VI | Cero advertencias | Simulación Gatling compilada con `-Xlint:all` y `failOnWarning` como el resto de tests | ✅ |
| VII | Sin interfaces especulativas | Ninguna interfaz nueva; `ProductRatings` ya existe | ✅ |
| VII | Sin requisitos no pedidos | Sin caché HTTP, sin caché distribuida, sin tamaños configurables, sin invalidación por producto | ✅ |
| VII | Trade-offs documentados | Tabla siguiente | ✅ |
| Hig. | Métricas finitas sin PII; logs | Etiquetas `cache`/`cache_manager`/`name`/`result` con valores fijos; sin logs nuevos con datos de usuario | ✅ |
| Hig. | Secretos por entorno | La prueba usa variables de entorno; ningún secreto en `load-test/` (la contraseña de la semilla es pública, `docs/seed-data.md`) | ✅ |
| DoD | OpenAPI | Sin cambios; `/v3/api-docs` comparado antes y después | ✅ |

**Resultado pre-Phase 0**: PASS, con dos dependencias nuevas justificadas por ADR (III).

**Resultado post-Phase 1** (tras data-model y contracts): PASS. Ningún contrato HTTP, tabla, evento
público ni límite de módulo cambia; las interfaces nuevas son operativas (configuración, métricas y
comando de carga, [contracts/operations.md](contracts/operations.md)).

## Evaluación de trade-offs (Principio VII)

| Elemento | Problema real que resuelve hoy | Alternativa simple descartada | Costo aceptado |
|----------|--------------------------------|-------------------------------|----------------|
| Caffeine + abstracción de Spring | FR-009 (acotada, caducidad), FR-019 (métricas), FR-010b (interruptor) | `ConcurrentMapCacheManager`: sin límites (R1) | 2 dependencias (ADR-009) |
| Fachada no transaccional `CatalogReads` | Un acierto no debe tomar conexión ni abrir transacción (SC-003) (R2) | `@Cacheable` en servicios transaccionales | 1 clase y una capa de delegación |
| Vistas record + mapper de aplicación | Guardar datos inmutables, no entidades Hibernate (R2) | Guardar entidades o respuestas HTTP con calificación | 5 records y 1 mapper; `CatalogMapper` cambia de fuente |
| Generaciones tras commit | FR-003/FR-004 sin la carrera de `evict` (R3) | `clear` tras commit; caducidad corta | Un cambio vacía el grupo entero; entradas viejas hasta salir por tamaño/TTL |
| Caché de calificaciones en `review` + `RatingCounts` | Reseñas frecuentes no vacían listados; sin ciclo de módulos (R4) | Evento escuchado por `catalog` (ciclo); siempre en vivo (no cumple SC-003) | 2 clases; `ReviewProductRatings` deja de ser transaccional |
| Una clase de generación por módulo | `review` no puede depender de `platform` (R5) | Utilidad en `platform` | ~30 líneas duplicadas |
| Caché desactivada en el perfil de test | Tests existentes insertan por SQL directo (R7) | Limpiar la caché en cada test | Los IT generales no ejercitan la caché; la cubren 3 IT dedicados |
| Gatling en scope test sin ejecuciones | Medición repetible con percentiles y aserciones (R8) | Arnés propio | 1 dependencia de test y 1 plugin (ADR-010) |
| Entorno `load-test/` con su compose | Datos de carga aislados y descartables (FR-014) | Volumen en la semilla | 1 compose, 3 scripts SQL y `run.sh` |

## Project Structure

### Documentation (this feature)

```text
specs/025-catalog-caching-performance/
├── plan.md               # Este archivo
├── research.md           # Phase 0 (R1–R14)
├── data-model.md         # Phase 1: vistas, claves, generaciones, datos de carga
├── quickstart.md         # Phase 1
├── contracts/
│   └── operations.md     # Phase 1: configuración, métricas, comando de carga
├── checklists/
│   └── requirements.md   # /speckit-specify
└── tasks.md              # Phase 2 (/speckit-tasks, aún no)
```

### Source Code (repository root)

```text
pom.xml                                                    # + starter-cache, caffeine, gatling (test), gatling-maven-plugin
docs/adr/ADR-009-catalog-cache.md                          # nuevo
docs/adr/ADR-010-load-testing.md                           # nuevo
docs/performance.md                                        # nuevo: prueba de carga, informes, revisión de índices
docs/observability.md                                      # modificado: métricas de caché
README.md                                                  # modificado: enlace a docs/performance.md
src/main/resources/application.yaml                        # + mangateca.cache.time-to-live
src/main/resources/db/migration/V15__index_review.sql      # nuevo (contenido según R11)
src/test/resources/application-test.yaml                   # + spring.cache.type: none

load-test/
├── compose.yaml                                           # PostgreSQL 18 tmpfs + pg_stat_statements
├── init/01-pg-stat-statements.sql                         # CREATE EXTENSION pg_stat_statements
├── data/load-data.sql                                     # volumen de carga (data-model §5)
├── verify-stock.sql                                       # SC-009
└── run.sh                                                 # orden única: reset, Gatling, acierto, stock (FR-011, FR-013)

src/main/java/com/mangateca/api/
├── platform/cache/
│   ├── CachingConfiguration.java                          # @EnableCaching + @EnableConfigurationProperties
│   └── CacheProperties.java                               # mangateca.cache.time-to-live (record validado, > 0)
├── catalog/
│   ├── config/CatalogCacheConfiguration.java              # CacheManagerCustomizer<CaffeineCacheManager>: 5 cachés catalog.* (R6)
│   ├── application/
│   │   ├── CatalogCache.java                              # generación + acceso a CacheManager + invalidateAfterCommit
│   │   ├── CatalogReads.java                              # fachada no transaccional usada por los controladores
│   │   ├── CatalogViewMapper.java                         # MapStruct entidad → vista
│   │   ├── ProductCard.java, ProductDetails.java, SeriesView.java, NamedView.java, CatalogPage.java
│   │   ├── ProductAdminService.java                       # modificado: invalidateAfterCommit en escrituras
│   │   └── ClassificationAdminService.java                # modificado: invalidateAfterCommit en escrituras
│   └── web/
│       ├── ProductController.java, SeriesController.java, ClassificationController.java   # usan CatalogReads
│       └── CatalogMapper.java                             # modificado: vista (+ calificación) → respuesta
└── review/
    ├── config/ReviewCacheConfiguration.java               # CacheManagerCustomizer<CaffeineCacheManager>: review.product-ratings
    └── application/
        ├── RatingCache.java                                   # generación de calificaciones
        ├── RatingCounts.java                                  # nuevo: consulta por lote readOnly
        ├── ReviewProductRatings.java                          # modificado: no transaccional, caché por producto
        ├── ReviewAuthorService.java                           # modificado: invalida tras commit
        └── ReviewModerationService.java                       # modificado: invalida tras commit

src/test/java/com/mangateca/api/
├── catalog/CatalogCacheIT.java                            # US1, US2, US5, FR-006–FR-008, FR-010a
├── catalog/CatalogCacheDisabledIT.java                    # FR-010b
├── catalog/application/CatalogCacheTests.java             # generación: commit, rollback, lectura concurrente
├── catalog/support/QueryCounter.java                      # sentencias de Hibernate por petición
├── review/ProductRatingsCacheIT.java                      # US2 escenario 5
├── review/application/RatingCacheTests.java               # generación de calificaciones
├── catalog/web/ProductControllerTests.java, SeriesControllerTests.java   # modificados: mock de CatalogReads
├── catalog/application/ProductQueryServiceIT.java         # sin cambios esperados
├── persistence/IndexReviewMigrationIT.java                # V15: índices esperados presentes/retirados; PK/únicas intactas
└── loadtest/CatalogAndPurchaseSimulation.java             # Gatling; no lo ejecuta surefire (no termina en Tests/IT)
```

**Structure Decision**: la caché vive en el módulo que posee los datos (`catalog` para el catálogo,
`review` para calificaciones). Boot crea un único `CaffeineCacheManager` y aplica todos los
`CacheManagerCustomizer`: cada módulo registra sus propias cachés en su paquete `config`, leyendo la
caducidad con `@Value("${mangateca.cache.time-to-live}")`, sin importar tipos de otro módulo.
`platform.cache` solo activa la caché y valida la propiedad al arrancar; ningún módulo importa sus
tipos. Con `spring.cache.type=none` los customizers de Caffeine no se aplican y Boot usa
`NoOpCacheManager`.

### Archivos existentes que se modifican

| Archivo | Feature de origen | Cambio | ¿Cambia un contrato? |
|---------|-------------------|--------|----------------------|
| `catalog/web/ProductController.java`, `SeriesController.java`, `ClassificationController.java` | 003 | Usan `CatalogReads` en vez de los servicios de consulta | No (mismas respuestas) |
| `catalog/web/CatalogMapper.java` | 003/023 | Fuente: vistas en lugar de entidades | No |
| `catalog/application/ProductAdminService.java`, `ClassificationAdminService.java` | 004 | `catalogCache.invalidateAfterCommit()` en cada escritura | No |
| `review/application/ReviewProductRatings.java` | 023 | Caché por producto, sin `@Transactional` de clase; lote vía `RatingCounts` | No (mismo puerto) |
| `review/application/ReviewAuthorService.java`, `ReviewModerationService.java` | 023 | `ratingCache.invalidateAfterCommit()` | No |
| `ProductControllerTests`, `SeriesControllerTests` (y `ClassificationController` si tiene) | 003 | Mock de `CatalogReads` | No (test) |
| `application.yaml`, `application-test.yaml` | 001 | Propiedad de caducidad; caché desactivada en test | No |
| `pom.xml` | 001 | Dependencias y plugin (ADR-009, ADR-010) | No |

`FlywayMigrationIT`/`SchemaDriftIT` se ajustan en `/speckit-tasks` si comprueban la última versión.

## Orden de implementación (R12)

1. Entorno y datos de carga + simulación → **informe de referencia** con el código actual.
2. Caché del catálogo + calificaciones + IT de frescura.
3. Revisión de índices → `V15` + documentación.
4. **Informe final** y `docs/performance.md`.

## Escenarios semilla (CLAUDE.md, desde la feature 011)

**Sin escenarios nuevos ni modificados**: la feature no añade entidades, estados, motivos ni
invariantes (R13). `V15` solo cambia índices. La carga completa de la semilla (V1–V8 con `V15`)
MUST pasar antes del commit (`SeedDataIT`). El volumen de carga vive en `load-test/` y no forma
parte de la semilla ni de `docs/seed-data.md`.

## Complexity Tracking

| Desviación | Por qué hace falta | Alternativa más simple rechazada porque |
|------------|--------------------|-----------------------------------------|
| Dos dependencias nuevas (Caffeine, Gatling) | FR-009/FR-019 y FR-011–FR-013 | Las opciones nativas no acotan la caché ni miden carga con percentiles y aserciones (R1, R8); ADR-009 y ADR-010 |
| Fachadas de caché no transaccionales | Un acierto no debe usar la base (SC-003) | `@Cacheable` dentro de la transacción toma conexión en cada petición (R2) |
