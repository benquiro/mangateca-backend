---
description: "Task list for 025-catalog-caching-performance"
---

# Tasks: Performance & Caching del catálogo

**Input**: Design documents from `/specs/025-catalog-caching-performance/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/operations.md](contracts/operations.md),
[quickstart.md](quickstart.md)

**Constitución**: v6.0.0

## Reglas de esta lista

- **Orden de fases (R12, FR-015)**: la prueba de carga y su **informe de referencia** se construyen **antes**
  que la caché y los índices, sobre el código actual. Por eso US3 (P2) va en la Phase 3, antes que US1/US2
  (P1). El informe final y la comparación cierran la feature (Phase 8).
- **Tests (Principio VI)**: solo los obligatorios y los que fija el plan:
  - Unitarios sin BD: `CatalogCache`/`RatingCache` (generación: commit, rollback, sin transacción, lectura
    concurrente con un cambio). La validación de `mangateca.cache.time-to-live` no lleva test propio
    (validación simple, opcional según VI).
  - IT con PostgreSQL: `CatalogCacheIT` (US1, US2, US5, FR-006–FR-008), `ProductRatingsCacheIT` (US2-5),
    `CatalogCacheDisabledIT` (FR-010b), `IndexReviewMigrationIT` (V15).
  - Sin tests de mappers, records ni configuración de Caffeine. La simulación Gatling **no** es un test de la
    suite: su nombre no termina en `Tests`/`IT` y surefire/failsafe no la ejecutan (`pom.xml` incluye solo
    `**/*Tests.java` y `**/*IT.java`).
- `ModularityTests`, `ApiApplicationTests`, `SchemaDriftIT`, `OpenApiContractIT`, `SeedDataIT` y los IT de
  catálogo y reseñas **ya existen**, corren en cada checkpoint y MUST seguir en verde sin cambiar sus
  aserciones (la caché está desactivada en `application-test.yaml`, R7).
- **Test-first**: las tareas `[TEST]` van antes que la implementación que cubren y deben fallar (o no compilar)
  hasta que exista.
- **Contar consultas (decisión pendiente de quickstart §1)**: estadísticas de Hibernate.
  Los IT de caché fijan `spring.jpa.properties.hibernate.generate_statistics=true` en su
  `@TestPropertySource` y usan `QueryCounter` (T006): `SessionFactory#getStatistics().clear()` antes de la
  petición y `getPrepareStatementCount()` después. «No consulta la base» = `0`. Todas las lecturas públicas
  del catálogo y de calificaciones pasan por JPA, así que el contador las ve.
- **IT con HTTP**: `@SpringBootTest(webEnvironment = RANDOM_PORT)` + `@AutoConfigureRestTestClient` +
  `@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class})` + `RestTestClient`, como los IT
  de `catalog` y `review`. Tokens con `TestTokens.token(…, List.of("ADMIN"), …)` y `List.of("CUSTOMER")`.
  Los IT de caché activan la caché con `@TestPropertySource(properties = "spring.cache.type=caffeine")`
  (contexto propio) y en `@BeforeEach` limpian datos (`CatalogTestData.clear()`, `ReviewTestData`) **y** todas
  las cachés (`cacheManager.getCacheNames().forEach(n -> cacheManager.getCache(n).clear())`).
- **Fronteras de módulo (Principio I, R4, R5)**: `catalog` no importa nada de `review` ni de `platform.cache`;
  `review` no importa `platform.cache`. Cada módulo registra sus cachés en su propio `config` y lee la
  caducidad con `@Value("${mangateca.cache.time-to-live}")`. `catalog` sigue leyendo calificaciones solo por
  el puerto `catalog.ProductRatings`.
- **Sin transacción en los aciertos (R2)**: `CatalogReads` y `ReviewProductRatings` **no** llevan
  `@Transactional`; delegan en componentes `readOnly` solo al fallar. `CatalogReads` llama al puerto
  `ProductRatings` directamente, **no** a `ProductQueryService.ratingsOf` (la clase tiene
  `@Transactional(readOnly = true)` y tomaría una conexión en cada acierto).
- **Errores no se guardan (FR-007)**: `Cache.get(key, Callable)` de Spring envuelve las excepciones del
  cargador en `Cache.ValueRetrievalException`; `CatalogCache` MUST desenvolverla y relanzar la causa
  original (`CatalogNotFoundException`, etc.) para que la respuesta sea la de siempre.
- **Contrato HTTP sin cambios**: rutas, parámetros, respuestas, errores y `/v3/api-docs` idénticos;
  `OpenApiContractIT` sin cambios.
- **Fuera de alcance** (spec): caché HTTP (cabeceras, CDN), caché distribuida, tamaños configurables,
  invalidación por producto, cachear disponibilidad de stock o rutas autenticadas.

## Format: `- [ ] [ID] [P?] [USn?] [Tipo] Descripción — ruta(s) — requisito / escenario`

- **[P]**: no comparte archivos con otra `[P]` de la misma fase y puede ir en paralelo una vez cumplidas sus
  dependencias. **Nunca** en tareas que tocan `CatalogCacheIT`, `CatalogReads` o `docs/performance.md`
  (compartidos entre historias).
- **[USn]**: historia de `spec.md` (US1 lecturas desde caché, US2 frescura, US3 prueba de carga, US4 índices,
  US5 métricas).
- **Tipo**: `[TEST]`, `[CODE]`, `[MIGRATION]`, `[LOAD]` (entorno, datos o ejecución de carga) o `[DOC]`.
- «**Modifica (003)**» marca un archivo existente de la feature 003 (análogo para otras).
- Abreviaturas: `catalog/` = `src/main/java/com/mangateca/api/catalog/`, `review/` =
  `src/main/java/com/mangateca/api/review/`, `platform/` = `src/main/java/com/mangateca/api/platform/`,
  `tcatalog/` = `src/test/java/com/mangateca/api/catalog/`, `treview/` = `src/test/java/com/mangateca/api/review/`,
  `tpersistence/` = `src/test/java/com/mangateca/api/persistence/`.

---

## Phase 1: Setup (dependencias, ADR y configuración)

**Purpose**: dependencias nuevas y propiedades; nada observable cambia todavía.

- [X] T001 [CODE] Añadir a `pom.xml` (ADR-009, ADR-010): `org.springframework.boot:spring-boot-starter-cache` y
  `com.github.ben-manes.caffeine:caffeine` **sin versión** (BOM de Boot); `io.gatling.highcharts:gatling-charts-highcharts`
  con `<scope>test</scope>` y versión en la propiedad `gatling.version`; plugin `io.gatling:gatling-maven-plugin` con
  versión en `gatling-maven-plugin.version` y **sin `<executions>`** (como `dependency-check-maven`). Versiones
  estables publicadas hace ≥ 2 semanas (consultar Context7/Maven Central). Comprobar: `./mvnw -B -q test-compile`
  sin advertencias y que `./mvnw -B verify` no invoca Gatling — FR-011, R1, R8
- [X] T002 [P] [DOC] Revisar `docs/adr/ADR-009-catalog-cache.md` y `docs/adr/ADR-010-load-testing.md` (ya
  redactados): versiones fijadas en T001, estado «Aceptado» y alternativas de R1/R8 — Principio III
- [X] T003 [P] [CODE] Añadir `mangateca.cache.time-to-live: 10m` a `src/main/resources/application.yaml` (con
  comentario «FR-009 / R6: caducidad máxima por entrada; la frescura la da la generación») y
  `spring.cache.type: none` a `src/test/resources/application-test.yaml` (comentario «R7: la suite inserta por
  SQL directo; los IT de caché la activan») — FR-009, FR-010b, R7
- [X] T004 [CODE] Crear `platform/cache/CacheProperties.java` (record `@ConfigurationProperties("mangateca.cache")`
  + `@Validated`, campo `Duration timeToLive` con `@NotNull` y `@DurationMin(nanos = 1)`),
  `platform/cache/CachingConfiguration.java` (`@Configuration`, `@EnableCaching`,
  `@EnableConfigurationProperties(CacheProperties.class)`) y `platform/cache/package-info.java` (`@NullMarked`).
  Ningún módulo importa estos tipos. Comprobar a mano que arrancar con `MANGATECA_CACHE_TIME_TO_LIVE=0s` falla
  (contracts/operations.md §1) — FR-009, FR-010b, R5

**Checkpoint**: `./mvnw -B verify` en verde (la suite corre con `spring.cache.type=none`).

---

## Phase 2: Foundational (bloquea US1, US2 y US5)

**Purpose**: vistas inmutables, generaciones y cachés registradas. Sin cambios de comportamiento todavía.

- [X] T005 [TEST] Crear `tcatalog/application/CatalogCacheTests.java` (unitario, `ConcurrentMapCacheManager` o
  `CaffeineCacheManager` en memoria, sin Spring): (a) sin transacción activa `invalidateAfterCommit()` incrementa la
  generación al instante; (b) con `TransactionSynchronizationManager.initSynchronization()` no incrementa hasta
  `afterCommit` y **no** incrementa con `afterCompletion(STATUS_ROLLED_BACK)`; (c) lectura concurrente: una carga
  que tomó la generación `g`, termina después de un `invalidate` y guarda bajo `g`, y la lectura siguiente (con
  `g+1`) vuelve a cargar; (d) una excepción del cargador sale como la excepción original (no
  `ValueRetrievalException`) y no deja entrada — FR-003, FR-004, FR-007, caso borde «lectura en curso y cambio a la vez»
- [X] T006 [P] [TEST] Crear `tcatalog/support/QueryCounter.java` (`@Component` de test o helper con
  `EntityManagerFactory`): `reset()` y `count()` sobre `SessionFactory#getStatistics().getPrepareStatementCount()`;
  lanza `IllegalStateException` si `isStatisticsEnabled()` es `false` — soporte de US1/US2
- [X] T007 [P] [CODE] Crear los records de vista en `catalog/application/`: `NamedView(UUID id, String name)`;
  `ProductCard` y `ProductDetails` con **exactamente** los campos de `ProductSummaryResponse` y
  `ProductDetailResponse` **menos** el resumen de calificaciones (data-model §1; `series` y `volumeNumber`
  `@Nullable`, `isbn` `@Nullable`); `SeriesView` con los campos de `SeriesResponse`; `CatalogPage<T>(List<T> content,
  int page, int size, long totalElements, int totalPages)`. Listas con `List.copyOf` en el constructor compacto,
  mismo orden que la respuesta actual — data-model §1, FR-002, FR-006
- [X] T008 [CODE] Crear `catalog/application/CatalogViewMapper.java` (MapStruct, `componentModel = "spring"`): entidad
  `Product`/`Series`/`Genre`/`Author`/`Publisher` → vista y `Page<E>` → `CatalogPage<V>`, replicando las reglas
  de orden y formato que hoy aplica `catalog/web/CatalogMapper.java` (autores y géneros ordenados igual, precio y
  fechas igual). Depende de T007 — R2
- [X] T009 [CODE] Crear `catalog/application/CatalogCache.java` (`@Component`): `AtomicLong` de generación (0 al
  arrancar); `long generation()`; `void invalidateAfterCommit()` (registra `TransactionSynchronization#afterCommit`
  si `TransactionSynchronizationManager.isSynchronizationActive()`, si no incrementa ya); `<V> V get(String cache,
  long generation, Object request, Supplier<V> loader)` con clave record `CacheKey(long generation, Object request)`
  y `cacheManager.getCache(cache).get(key, loader::get)`, desenvolviendo `Cache.ValueRetrievalException`. Constantes
  con los cinco nombres `catalog.product-pages`, `catalog.product-details`, `catalog.series-volumes`,
  `catalog.series-details`, `catalog.classification-pages`. T005 en verde — R3, FR-003, FR-004, FR-007
- [X] T010 [P] [CODE] Crear `catalog/config/CatalogCacheConfiguration.java`: bean
  `CacheManagerCustomizer<CaffeineCacheManager>` que llama `registerCustomCache` para las cinco cachés con
  `Caffeine.newBuilder().maximumSize(n).expireAfterWrite(ttl).recordStats().build()`; tamaños **fijos** 2.000
  (`product-pages`), 10.000 (`product-details`), 2.000 (`series-volumes`), 2.000 (`series-details`), 500
  (`classification-pages`); `ttl` con `@Value("${mangateca.cache.time-to-live}") Duration` — R6, FR-009
- [X] T011 [P] [CODE] Crear `review/application/RatingCache.java` (misma semántica que `CatalogCache`, ~30 líneas
  duplicadas a propósito, R5; nombre `review.product-ratings`) y `review/config/ReviewCacheConfiguration.java`
  (customizer con `maximumSize(20_000)`, `expireAfterWrite(ttl)`, `recordStats()`) — R4, R6

**Checkpoint**: `./mvnw -B verify` en verde; `ModularityTests` sin dependencias nuevas entre módulos.

---

## Phase 3: User Story 3 - Medir la tienda con visitantes concurrentes (Priority: P2) — informe de referencia

**Goal**: prueba de carga repetible, con su entorno y datos, y el informe de referencia sobre el código actual.

**Independent Test**: con `load-test/` levantado y el volumen cargado, `load-test/run.sh` produce un
informe por tipo de petición y `verify-stock.sql` devuelve 0 filas (quickstart §3.1–3.2).

> Va antes que US1/US2 porque FR-015 exige la referencia sin caché y antes de `V15` (R12). Si se ejecuta tras la
> caché, usar `SPRING_CACHE_TYPE=none` y sin `V15` (quickstart §3.2).

- [X] T012 [P] [US3] [LOAD] Crear `load-test/compose.yaml`: servicio `postgres` con la **misma imagen y etiqueta**
  que el `compose.yaml` de la raíz, nombre de proyecto propio (`name: mangateca-load-test`), puerto local `5433`,
  `tmpfs` en `/var/lib/postgresql` (descartable con `down`), `command: postgres -c
  shared_preload_libraries=pg_stat_statements -c pg_stat_statements.track=all`, credenciales por variables de
  entorno con valores locales por defecto, y `load-test/init/01-pg-stat-statements.sql` (`CREATE EXTENSION IF NOT
  EXISTS pg_stat_statements;`) montado en `/docker-entrypoint-initdb.d` — FR-014, R9
- [X] T013 [US3] [LOAD] Crear `load-test/data/load-data.sql` (una transacción, `generate_series`, ejecutado tras
  Flyway V1–V14 y sin semilla): **productos n = 1–10.000 `PUBLISHED`** con `first_published_at` variado y
  **n = 10.001–10.500 en borrador o despublicados**; 2.000 autores, 30 géneros, 50 editoriales, 1.000 series (~60 %
  de productos con serie y volumen único por serie; **las series 1–50 con al menos 3 volúmenes publicados**);
  títulos generados con un **vocabulario fijo** de palabras (lista en el propio script, p. ej. 200 palabras
  combinadas de dos en dos) para que los términos de búsqueda de T015 den resultados; stock: 1 nivel + 1 movimiento inicial por producto (9.980 con 1.000.000 de unidades,
  20 «escasos» con 5); 2.000 clientes `CUSTOMER` con la contraseña de la semilla (`Mangateca2026!`, mismo hash
  que `db/seed`) y una dirección por defecto; 100.000 reseñas visibles en ~5.000 productos. **IDs
  deterministas** (`md5('load:product:' || n)::uuid`, `md5('load:customer:' || n)::uuid`, emails
  `load-customer-NNNN@example.com`; escasos = productos 1–20) para que la simulación los calcule sin
  consultar. Respetar todas las `CHECK`, únicas y FK de V1–V14 y `cantidad = suma de movimientos`. Termina con un
  bloque `DO` que aborta si algún recuento difiere. Cargar en < 2 min — data-model §5, FR-014, R9
- [X] T014 [P] [US3] [LOAD] Crear `load-test/verify-stock.sql`: una fila por producto que incumpla SC-009
  (cantidad < 0; cantidad ≠ suma de sus movimientos; unidades vendidas + reservadas > stock inicial), leyendo
  las tablas reales de inventario y órdenes de V5/V7; ninguna fila = pasa — FR-014a, SC-009
- [X] T015 [US3] [LOAD] Crear `src/test/java/com/mangateca/api/loadtest/CatalogAndPurchaseSimulation.java` (DSL
  Java de Gatling, compila con `-Xlint:all` y `failOnWarning`): parámetros por propiedades del sistema
  `baseUrl` (`http://localhost:8080`), `users` (100), `duration` (`10m`), `rampUp` (`1m`), `buyers` (0.2),
  `seed` (semilla fija del generador aleatorio, para repetir la misma secuencia). Escenario de calentamiento
  (grupo `warmup`, excluido de las aserciones) seguido de:
  **Grupos por petición (R10, C1)**: en Gatling una aserción sobre un grupo mide el *cumulated response time* de
  cada ejecución del grupo, no cada petición. Por eso **cada petición va en su propia ejecución de grupo**
  (`group("browse").on(exec(req))` por paso, nunca varios pasos dentro de un mismo `group`), y así el tiempo de
  cada ejecución es el de una sola petición.
  **Navegación** (1 − `buyers`), grupo `browse`, peticiones `list`, `filter` (género, autor, editorial, tipo,
  rango de precio), `search`, `detail`, `series`, `volumes`, `menus` (géneros, autores, editoriales, series).
  **Distribución de popularidad (R10, C2)**: el 80 % de las peticiones de navegación salen del **conjunto
  popular**, ejecutadas dentro del grupo anidado `group("browse").on(group("repeat").on(exec(req)))`: las 3
  primeras páginas del listado con cada orden admitido, 20 combinaciones fijas de filtros (página 0), 10 términos
  de búsqueda fijos (página 0), los productos 1–500 de T013 (detalle) y las series 1–50 (detalle y primera página
  de volúmenes) y los cuatro menús en su página 0. El 20 % restante es **cola larga**, con elección uniforme
  (cualquier producto **publicado**, n = 1–10.000, cualquier serie con volúmenes publicados, página, filtro o
  término de una lista de 200 sacados del vocabulario de T013). Nunca se piden los productos 10.001–10.500: un 404
  contaría como error de SC-002. La misma distribución se usa en la referencia y en el informe final.
  **Compra** (`buyers`), grupo `purchase` (también una petición por ejecución): `POST /api/v1/auth/login` con un
  cliente distinto (feeder circular de los 2.000 `load-customer-NNNN@example.com`), `DELETE
  /api/v1/carts/me/items`, `POST /api/v1/carts/me/items` (1–2 productos; con probabilidad 0,3 uno escaso, 1–20),
  `GET /api/v1/carts/me` para leer el total, `POST /api/v1/orders` con `PlaceOrderRequest` (`expectedTotal` = total
  del carrito, `shippingAddress` fija derivada de `NNNN`) y `POST /api/v1/orders/{orderId}/payments` con
  `PayOrderRequest` (`paymentToken` = `tok_load_test`; `tok_declined` es el único que la pasarela simulada rechaza).
  **Stock insuficiente esperado (US3-5, E3)**: un `409` cuenta como correcto **solo** si su `type` es
  `urn:mangateca:problem:cart-insufficient-stock`, `urn:mangateca:problem:product-out-of-stock` o
  `urn:mangateca:problem:insufficient-stock` (check con `jsonPath("$.type")`); cualquier otro `409` es fallo y el
  usuario abandona el recorrido tras un `409` esperado.
  **Aserciones**: `details("browse")` p95 < 300 ms y p99 < 800 ms (SC-001); `details("browse", "repeat")`
  p95 < 50 ms (SC-003); `details("purchase")` p95 < 1 s (SC-008); `global().failedRequests().percent().lt(0.1)`
  (SC-002); toda petición con `status().not(5xx)` vía check que la marca KO (SC-002, SC-008). Caso borde «muchas
  peticiones de una página recién caducada»: no tiene test propio; lo cubre `Cache.get(key, loader)` atómico por
  clave (R1) y esta prueba. FR-011, FR-012, FR-013, R10
- [X] T016 [US3] [LOAD] Crear `load-test/run.sh` (bash, `set -euo pipefail`, ejecutable), la **orden única** de
  FR-011. Pasa sus argumentos `-D…` a Gatling. Pasos:
  (0) **comprobaciones previas**, que abortan con mensaje claro: `MANGATECA_OBSERVABILITY_METRICS_PASSWORD`
  definida (contracts §4); `/actuator/prometheus` responde con esa credencial; `GET /api/v1/products?size=1`
  devuelve `totalElements = 10000` (la app apunta a la base de carga y no a la de desarrollo, U4);
  (1) lanzar `./mvnw -B gatling:test -Dgatling.simulationClass=com.mangateca.api.loadtest.CatalogAndPurchaseSimulation
  "$@"` **en segundo plano**;
  (2) esperar `rampUp` (leído de los argumentos, por defecto `1m`) y **entonces** ejecutar
  `pg_stat_statements_reset()` vía `docker compose -f load-test/compose.yaml exec -T postgres psql` y guardar
  `/actuator/prometheus` (`cache_gets_total`): la ventana medida excluye el calentamiento (SC-003, R12);
  (3) esperar a Gatling y guardar su código de salida;
  (4) volver a leer las métricas y calcular la **tasa de acierto agregada** = Σ`hit` / Σ(`hit`+`miss`) de las seis
  cachés en la ventana. Si no hay series `cache_*`, la caché está desactivada y la tasa es `n/a`; si las hay,
  < 80 % es fallo;
  (5) total de `calls` de `pg_stat_statements` en la ventana (excluidas las sentencias de `pg_stat_statements`,
  de Flyway y las del propio script);
  (6) `verify-stock.sql`: alguna fila es fallo (FR-014a, SC-009);
  (7) p95 del grupo `browse` leído de `target/gatling/<última>/js/stats.json`;
  (8) si `BASELINE=<ruta a un summary.txt de referencia>` está definida, comparar con él (SC-004): llamadas a la base
  ≥ 70 % menos y p95 `browse` ≥ 50 % menor, o fallo.
  Escribe `target/load-test/summary.txt` (fecha, commit, argumentos, `SPRING_CACHE_TYPE`, código de Gatling, tasa
  de acierto, llamadas a la base, p95 `browse`, filas de stock, comparación con `BASELINE` si la hay) y termina con
  código distinto de 0 si falla una comprobación previa, Gatling, la tasa de acierto, la coherencia de stock o la
  comparación — FR-011, FR-013, FR-014a, SC-003, SC-004, SC-009
- [X] T017 [US3] [DOC] Crear `docs/performance.md` con: preparar el entorno (T012/T013, orden exacto: `compose up`,
  arrancar la app **sin perfil `dev`** contra el puerto 5433 con `SPRING_DOCKER_COMPOSE_ENABLED=false` (si no, con
  `spring-boot:run` la integración de Compose levanta el `compose.yaml` de la raíz y la app usa la base de
  desarrollo), `SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5433/mangateca`, `SPRING_DATASOURCE_USERNAME` y
  `SPRING_DATASOURCE_PASSWORD` de `load-test/compose.yaml`, y luego cargar el volumen), la orden única
  `load-test/run.sh` de contracts/operations.md §3 y qué comprueba, la distribución de popularidad (80 % conjunto
  popular / 20 % cola larga), la definición de cada medida (tasa de acierto agregada, llamadas a la base en la
  ejecución solo de navegación), los valores de `MANGATECA_RATE_LIMIT_*` usados (`1000000` y `100000`, solo en este
  entorno), cómo descartar y repetir (`compose down`), el caso borde sin límite elevado (respuestas `429`), cómo
  desactivar la caché, y secciones vacías «Informe de referencia», «Informe final» y «Revisión de índices»;
  enlazarlo desde `README.md` — FR-011, FR-014, FR-015, R14
- [X] T018 [US3] [LOAD] Ejecutar la prueba de referencia (código actual, o `SPRING_CACHE_TYPE=none` y sin `V15`)
  con **dos** ejecuciones de `load-test/run.sh`, cada una con el entorno recién cargado: (a) la mezcla completa
  (`-Dbuyers=0.2`) para SC-001, SC-002, SC-008 y SC-009; (b) **solo navegación** (`-Dbuyers=0`) para las llamadas a
  la base de SC-004, que así no incluyen las consultas de la compra (U1). Sin caché, la aserción de
  `browse/repeat` (SC-003) puede fallar y `run.sh` terminar en fallo: se registra igual. Registrar en
  `docs/performance.md` → «Informe de referencia»: fecha, commit, configuración, p50/p95/p99, peticiones/s y % de
  errores por grupo y petición, llamadas a la base de (b), resultado de `verify-stock.sql` y veredicto
  (`target/load-test/summary.txt` + informe HTML).
  Si aparece sobreventa o 5xx en `purchase`, anotarlo en «Notas de implementación» y abrir una tarea en
  Phase 8 solo si impide SC-008/SC-009 (supuesto de la spec) — FR-015, US3-1, US3-3, US3-5

**Checkpoint**: informe de referencia registrado; `./mvnw -B verify` en verde y sin ejecutar Gatling.

---

## Phase 4: User Story 1 - Navegar el catálogo sin esperas (Priority: P1) 🎯 MVP

**Goal**: las lecturas públicas repetidas del catálogo se sirven desde caché con respuestas idénticas.

**Independent Test**: misma página del listado, mismo detalle y mismo menú pedidos dos veces: respuestas idénticas
y la segunda con `QueryCounter.count() == 0`.

### Tests for User Story 1 ⚠️

- [X] T019 [US1] [TEST] Crear `tcatalog/CatalogCacheIT.java` (caché y estadísticas activadas, ver «Reglas»):
  (US1-1) dos peticiones de `GET /api/v1/products` con mismos filtros, orden y tamaño → cuerpos iguales y la
  segunda con 0 sentencias; (US1-2) detalle dos veces → igual y 0; (US1-3) cada menú (géneros, autores,
  editoriales, series), detalle de serie y volúmenes de serie dos veces → 0 en la segunda; (US1-4 / FR-006)
  anónimo y `CUSTOMER` piden la misma lectura → cuerpos iguales y la del segundo con 0; (US1-5 / FR-007)
  parámetros inválidos (p. ej. `size` mayor que el máximo, `page=-1`) → mismo `ProblemDetail` que hoy y ninguna
  entrada nueva (`estimatedSize()` de la caché nativa sin cambio); producto inexistente y no publicado → 404 dos
  veces, **ambas** con sentencias > 0; página más allá de la última → página vacía, la segunda desde caché
  (caso borde) — US1-1…US1-5, FR-001, FR-002, FR-005–FR-007
- [X] T020 [P] [US1] [TEST] Crear `tcatalog/CatalogCacheDisabledIT.java` (`spring.cache.type=none`): el
  `CacheManager` es `NoOpCacheManager`, la segunda lectura del listado y del detalle consulta la base
  (sentencias > 0) y el cuerpo es igual al de la primera — FR-010, FR-010b

### Implementation for User Story 1

- [X] T021 [US1] [CODE] Crear `catalog/application/CatalogReads.java` (`@Service`, **sin** `@Transactional`):
  `searchProducts(ProductSearchCriteria, Pageable)` → `CatalogPage<ProductCard>`; `product(UUID)` →
  `ProductDetails`; `volumes(UUID seriesId, Pageable)` → `CatalogPage<ProductCard>`; `series(UUID)` →
  `SeriesView`; `genres`/`authors`/`publishers(Pageable)` → `CatalogPage<NamedView>`; `seriesPage(Pageable)` →
  `CatalogPage<SeriesView>`; `ratingsOf(Collection<UUID>)` → delega en el puerto `catalog.ProductRatings`
  (no en `ProductQueryService`). Cada lectura toma `catalogCache.generation()` **antes** de cargar y usa como
  `request` un record con la petición normalizada (data-model §2: criterios, orden ya traducido, número y tamaño
  de página; `tipo` ∈ {GENRES, AUTHORS, PUBLISHERS, SERIES} para `classification-pages`). Al fallar delega en
  `ProductQueryService`/`ClassificationQueryService` (sin cambios) y mapea con `CatalogViewMapper` — FR-001,
  FR-005, FR-008, R2, R3
- [X] T022 [US1] [CODE] **Modifica (003/023)** `catalog/web/ProductController.java`, `SeriesController.java` y
  `ClassificationController.java` para usar solo `CatalogReads`, y `catalog/web/CatalogMapper.java` para mapear
  vista (+ `ProductRating`) → respuesta en lugar de entidad. Mismas rutas, validaciones y respuestas — FR-002,
  contrato HTTP sin cambios
- [X] T023 [US1] [TEST] **Modifica (003)** `tcatalog/web/ProductControllerTests.java`,
  `SeriesControllerTests.java` y `ClassificationControllerTests.java`: mockear `CatalogReads` con vistas en lugar
  de los servicios de consulta, sin cambiar las aserciones de respuesta. T019, T020 y la suite en verde

**Checkpoint**: `./mvnw -B verify` en verde; `OpenApiContractIT` sin cambios.

---

## Phase 5: User Story 2 - Ver siempre los cambios del catálogo al instante (Priority: P1)

**Goal**: todo cambio guardado del catálogo o de reseñas se ve en la lectura siguiente; nada no guardado altera
la caché; stock y lecturas de otros módulos nunca desde caché.

**Independent Test**: llenar la caché, aplicar el cambio por la API de administración y volver a leer.

### Tests for User Story 2 ⚠️

- [X] T024 [US2] [TEST] Ampliar `tcatalog/CatalogCacheIT.java` (todos los cambios por HTTP con token `ADMIN`,
  tras llenar la caché): (US2-1) cambio de precio con `PUT` → detalle y página del listado muestran el precio
  nuevo; (US2-2) despublicar → detalle 404 y fuera de listado, volúmenes de su serie y búsqueda; (US2-3) publicar
  un borrador → aparece en listado, serie y menús que antes no lo incluían; (caso borde) PUBLICADO →
  DESPUBLICADO → PUBLICADO reflejado en cada paso; (US2-4) renombrar y borrar género, autor, editorial y serie
  → menús, listados y detalles afectados lo reflejan; (FR-004) `PUT` con versión obsoleta → `409` y la lectura
  siguiente sale de caché (0 sentencias, mismo cuerpo); (US2-6 / FR-008) `GET /api/v1/stock-availabilities` dos
  veces tras un ajuste de stock → refleja el ajuste y ambas consultan; (FR-008, caso borde) con el detalle en
  caché, cambiar el precio y añadir el producto al carrito de un `CUSTOMER` → el carrito usa el precio nuevo; tras
  despublicar, el checkout lo rechaza como hoy — US2-1…US2-4, US2-6, FR-003, FR-004, FR-008, SC-005
- [X] T025 [P] [US2] [TEST] Crear `treview/ProductRatingsCacheIT.java` (caché activada, datos con
  `ReviewTestData`): con detalle y listado leídos, crear, editar y borrar una reseña (autor) y ocultarla y
  mostrarla (moderación `ADMIN`) → la lectura siguiente del detalle y del listado muestra el resumen nuevo; sin
  cambios, la segunda lectura de calificaciones no consulta (0 sentencias); un error de reseña (p. ej. duplicada)
  no cambia lo cacheado — US2-5, FR-003, FR-004, SC-005
- [X] T026 [P] [US2] [TEST] Crear `treview/application/RatingCacheTests.java` con los casos (a)–(c) de T005 sobre
  `RatingCache` — FR-003, FR-004

### Implementation for User Story 2

- [X] T027 [US2] [CODE] **Modifica (004)** `catalog/application/ProductAdminService.java` (`create`, `replace`,
  `changeStatus`, `delete`) y `ClassificationAdminService.java` (`createAuthor`, `renameAuthor`, `deleteAuthor`,
  `createPublisher`, `renamePublisher`, `deletePublisher`, `createGenre`, `renameGenre`, `deleteGenre`,
  `createSeries`, `updateSeries`, `deleteSeries`): llamar `catalogCache.invalidateAfterCommit()` dentro de la
  transacción, **después** de validar (una excepción antes no registra nada; un rollback no incrementa) —
  FR-003, FR-004, data-model §3
- [X] T028 [US2] [CODE] Crear `review/application/RatingCounts.java` (`@Component`,
  `@Transactional(readOnly = true)`, `Map<UUID, ProductRating> countVisible(Collection<UUID>)` con la consulta
  actual `countVisibleByProductIdIn`) y **modificar (023)** `review/application/ReviewProductRatings.java`:
  quitar `@Transactional` de clase; tomar la generación de `RatingCache` antes de leer; buscar cada ID en
  `review.product-ratings`; pedir los faltantes en **una** llamada a `RatingCounts`; guardar cada uno (los
  ausentes como `ProductRating.empty()`). Mismo puerto `catalog.ProductRatings` — R4, FR-003, Principio IV (sin N+1)
- [X] T029 [US2] [CODE] **Modifica (023)** `review/application/ReviewAuthorService.java` (`create`, `edit`,
  `delete`) y `ReviewModerationService.java` (`changeStatus`): `ratingCache.invalidateAfterCommit()` tras validar.
  T024–T026 en verde — FR-003, FR-004

**Checkpoint**: `./mvnw -B verify` en verde (incluidos IT de `review`, `cart`, `order`).

---

## Phase 6: User Story 5 - Observar la caché en funcionamiento (Priority: P3)

**Goal**: aciertos, fallos, descartes y tamaño por caché en `/actuator/prometheus`, sin PII.

**Independent Test**: tras lecturas repetidas, las métricas muestran `hit` y `miss` por caché del catálogo.

- [X] T030 [US5] [TEST] Ampliar `tcatalog/CatalogCacheIT.java`: tras leer dos veces listado, detalle y un menú,
  `GET /actuator/prometheus` con la credencial del recolector contiene `cache_gets_total` con `result="hit"` y
  `result="miss"`, `cache_evictions_total` y `cache_size` para cada uno de los seis valores de `cache` de
  contracts/operations.md §2; las líneas `cache_*` solo tienen las etiquetas `cache`, `cache_manager`, `name` y
  `result` (las de Boot y Micrometer; si la salida real difiere, corregir contracts §2 y el test con la salida
  observada), y no contienen el UUID del producto leído ni el texto buscado — US5-1, US5-2, FR-019, FR-020
- [X] T031 [US5] [CODE] Asegurar que las seis cachés quedan registradas en el `CaffeineCacheManager` antes de que
  `CacheMetricsRegistrar` enlace las métricas (customizers de T010/T011); corregir solo si T030 falla. Sin
  métricas propias — FR-019
- [X] T032 [P] [US5] [DOC] **Modifica (019)** `docs/observability.md`: sección «Caché del catálogo» con las cuatro
  métricas, sus etiquetas, los seis valores de `cache`, cómo calcular la tasa de acierto y que con
  `spring.cache.type=none` no existen — FR-019, FR-020

**Checkpoint**: `./mvnw -B verify` en verde.

---

## Phase 7: User Story 4 - Índices que acompañan a las consultas reales (Priority: P2)

**Goal**: índices añadidos y retirados con evidencia, en una migración versionada y documentada.

**Independent Test**: con el volumen cargado, `EXPLAIN (ANALYZE, BUFFERS)` de cada consulta revisada sin
recorrido secuencial sobre tablas > 10.000 filas con filtro selectivo; `docs/performance.md` lista cada decisión.

- [X] T033 [US4] [LOAD] Con el entorno de carga, la caché activada y tras una ejecución de la simulación, extraer
  de `pg_stat_statements` las consultas por llamadas y tiempo total; añadir las frecuentes de administración,
  informes (`order_lines.product_id`), lista de deseos, avisos, auditoría y reseñas leyendo sus repositorios;
  `EXPLAIN (ANALYZE, BUFFERS)` de cada una; `pg_stat_user_indexes` + definiciones para índices sin uso o cubiertos
  por otro. Verificar las hipótesis de R11 (`products_pub_created_idx`, `products_pub_type_idx`,
  `products.publisher_id`, FK sin índice `refunds.order_id`, `refresh_tokens.replaced_by`,
  `order_lines.product_id`, solapamiento `reviews_product_created_idx`/`reviews_product_rating_visible_idx`).
  Registrar en `docs/performance.md` → «Revisión de índices», **por tabla**: consultas frecuentes, índice que sirve
  cada una y decisión (añadir/retirar/mantener) con motivo y plan antes — FR-016, FR-018, R11
- [X] T034 [US4] [TEST] Crear `tpersistence/IndexReviewMigrationIT.java` (estilo `SalesReportIndexMigrationIT`):
  (a) V15 aplicada con éxito; (b) cada índice añadido en T033 existe con sus columnas y predicado; (c) cada índice
  retirado ya no existe; (d) todo índice que sostiene una clave primaria o una restricción única
  (`pg_constraint.contype IN ('p','u')`) sigue existiendo; (e) no quedan dos índices de la misma tabla con las
  mismas columnas iniciales y el mismo predicado — FR-017, SC-007
- [X] T035 [US4] [MIGRATION] Crear `src/main/resources/db/migration/V15__index_review.sql` (transaccional, sin
  `CONCURRENTLY`; comentario por sentencia con el motivo de T033): `CREATE INDEX` de los que faltan y
  `DROP INDEX` de los duplicados o sin uso; **nunca** índices de clave primaria ni de unicidad. **Modificar**
  `tpersistence/FlywayMigrationIT.java` solo si enumera versiones (añadir V15). T034, `SchemaDriftIT` y
  `SeedDataIT` en verde — FR-017, Principio IV
- [X] T036 [US4] [LOAD] Con `V15` aplicada y el volumen cargado, repetir `EXPLAIN (ANALYZE, BUFFERS)` de las
  consultas revisadas y anotar en `docs/performance.md` el plan después de cada cambio: ninguna recorre por completo
  una tabla > 10.000 filas con filtro selectivo — US4-1…US4-3, SC-007

**Checkpoint**: `./mvnw -B verify` en verde, `SeedDataIT` incluido.

---

## Phase 8: Datos semilla (CLAUDE.md, desde 011)

- [X] T037 [DOC] Confirmar que la feature no añade entidades, estados, motivos ni invariantes (R13): sin cambios en
  `db/seed` ni en `docs/seed-data.md`. Ejecutar `./mvnw -B verify -Dtest=SeedDataIT` (semilla V1–V8 sobre V1–V15)
  y registrar el resultado en «Notas de implementación». El volumen de `load-test/` no se añade al catálogo de
  escenarios — plan «Escenarios semilla», spec (supuestos)

---

## Phase 9: Informe final, Polish & Cross-Cutting Concerns

- [X] T038 [US3] [LOAD] Ejecutar la prueba final (caché activada, `V15`, entorno reiniciado con `compose down`) con
  las mismas dos ejecuciones de `load-test/run.sh` que T018 (mezcla completa y `-Dbuyers=0`); la de solo
  navegación con `BASELINE=<summary.txt de la referencia -Dbuyers=0>` para que compare SC-004. Ambas MUST terminar
  con código 0. Registrar en `docs/performance.md` → «Informe final» lo mismo que T018 más la tasa de acierto
  agregada de la ejecución completa y una tabla comparativa con la referencia por grupo y petición, con veredicto
  por criterio: SC-001, SC-002, SC-003 (tasa de acierto agregada ≥ 80 %, `browse/repeat` p95 < 50 ms), SC-004
  (≥ 70 % menos llamadas a la base y ≥ 50 % menos p95 `browse`, ambos de las ejecuciones `-Dbuyers=0`), SC-008,
  SC-009 — FR-013, FR-014a, FR-015, US3-2, US3-4
- [X] T039 [US3] [LOAD] Caso borde quickstart §3.4: `load-test/run.sh -Dusers=10 -Dduration=1m` **sin** las
  variables `MANGATECA_RATE_LIMIT_*`; confirmar que termina con fallo y respuestas `429`, y anotarlo en
  `docs/performance.md`
- [X] T040 [US3] [LOAD] Medir SC-006 como lo define la feature 003 (un solo cliente, peticiones secuenciales; no
  existe un IT de rendimiento de 003 que lo cubra): con `SPRING_CACHE_TYPE=none`, `V15` aplicada y el volumen de
  carga, `load-test/run.sh -Dusers=1 -Dbuyers=0 -DrampUp=0s -Dduration=5m`. El veredicto sale del p95 de las
  peticiones `list`, `filter` y `search` del informe (< 500 ms), no del código de salida (sin caché, la aserción de
  `browse/repeat` falla por diseño). Registrar en `docs/performance.md` — SC-006
- [X] T041 [P] [CODE] Comprobar que `/v3/api-docs` es idéntico antes y después (`OpenApiContractIT` sin cambios) y
  ejecutar `./mvnw -B dependency-check:check` (ADR-008) con las dependencias nuevas; resolver CVSS ≥ 7 fijando
  versión o con supresión justificada en `config/dependency-check-suppressions.xml` — contrato HTTP, R8 (riesgo)
- [X] T042 [DOC] Ejecutar quickstart §2 (perfil `dev`: `miss` + `hit` en métricas, precio nuevo tras cambio de
  administración) y `./mvnw -B verify` completo; registrar resultado y desviaciones en «Notas de implementación»

---

## Dependencies & Execution Order

### Grafo de dependencias entre fases

```text
Phase 1 (Setup: T001 → T002, T003, T004)
   │
   ├── Phase 3 (US3 referencia: T012, T014 ∥ → T013 → T015 → T016 → T017 → T018)   ← solo necesita T001
   │
Phase 2 (Foundational: T005, T006, T007 ∥ → T008, T009 → T010, T011)
   │
Phase 4 (US1: T019, T020 → T021 → T022 → T023)          ← tras T018 (referencia sin caché)
   │
Phase 5 (US2: T024, T025, T026 → T027, T028 → T029)     ← comparte CatalogCacheIT y CatalogReads con US1
   │
Phase 6 (US5: T030 → T031; T032)                         ← necesita las seis cachés (T010, T011)
   │
Phase 7 (US4: T033 → T034 → T035 → T036)                 ← necesita el entorno de US3
   │
Phase 8 (T037) → Phase 9 (T038 → T039, T040, T041, T042)
```

### Dentro de cada fase

- `[TEST]` antes que su implementación (deben fallar primero).
- Phase 2: T007 antes que T008; T005 antes que T009; T010 y T011 en paralelo tras T009.
- Phase 3: T013 necesita T012 y los esquemas V1–V14; T015 necesita los IDs deterministas de T013; T016 necesita
  T014 y T015.
- Phase 5: T027 hace pasar la parte de catálogo de T024; T028 → T029 hacen pasar T025.
- Phase 7: T034 se escribe con las decisiones de T033 y debe fallar hasta T035.

## Parallel Opportunities (por fase)

- Phase 1: T002 y T003 en paralelo tras T001.
- Phase 2: T005, T006 y T007 en paralelo; luego T010 y T011.
- Phase 3: T012 y T014 en paralelo; Phase 3 completa puede avanzar en paralelo con Phase 2 (archivos disjuntos).
- Phase 5: T025 y T026 en paralelo con T024.
- Phase 9: T041 en paralelo tras T038; T039 y T040 en serie (usan el mismo entorno de carga y escriben en
  `docs/performance.md`).

### Parallel Example: Foundational

```text
T005 CatalogCacheTests       (tcatalog/application/)
T006 QueryCounter            (tcatalog/support/)
T007 records de vista        (catalog/application/*View, ProductCard, ProductDetails, CatalogPage)
```

### Parallel Example: User Story 2

```text
T024 CatalogCacheIT (frescura)   → T027 servicios de administración del catálogo
T025 ProductRatingsCacheIT       → T028 RatingCounts + ReviewProductRatings → T029 servicios de reseñas
T026 RatingCacheTests
```

## Trazabilidad FR → tareas

| FR | Tareas |
|----|--------|
| FR-001, FR-002 | T007, T008, T019, T021, T022 |
| FR-003, FR-004 | T005, T009, T024–T029 |
| FR-005 | T019, T021, T024 |
| FR-006 | T019 |
| FR-007 | T005, T009, T019 |
| FR-008 | T021, T024 |
| FR-009 | T003–T004, T010, T011 |
| FR-010, FR-010b | T003, T020 |
| FR-010a | T024, T025 |
| FR-011–FR-013 | T001, T015, T016, T017, T039 |
| FR-014, FR-014a | T012–T014, T016, T018, T038 |
| FR-015 | T018, T038 |
| FR-016–FR-018 | T033–T036 |
| FR-019, FR-020 | T030–T032 |

## Trazabilidad escenarios → tests

| Escenario | Test / evidencia |
|-----------|------------------|
| US1-1…US1-5 | `CatalogCacheIT` (T019) |
| US2-1…US2-4, US2-6 | `CatalogCacheIT` (T024) |
| US2-5 | `ProductRatingsCacheIT` (T025) |
| US3-1…US3-5 | Simulación + `verify-stock.sql` (T018, T038) |
| US4-1…US4-3 | `IndexReviewMigrationIT` (T034) + `docs/performance.md` (T033, T036) |
| US5-1, US5-2 | `CatalogCacheIT` (T030) |
| Lectura concurrente con cambio | `CatalogCacheTests` (T006c), `RatingCacheTests` (T026) |
| SC-006 | Ejecución de un solo cliente (T040) |

## Implementation Strategy

### MVP (Setup + Foundational + referencia + US1 + US2)

La caché solo es entregable con su frescura: US1 sin US2 serviría datos viejos. El MVP es Phases 1–5, con el
informe de referencia (Phase 3) tomado antes de activar la caché.

### Entrega incremental

1. Setup + Phase 3 → entorno de carga e informe de referencia.
2. Foundational + US1 + US2 → caché con frescura.
3. US5 → métricas y documentación de observabilidad.
4. US4 → revisión de índices y `V15`.
5. Semilla → informe final y polish.

Commits sugeridos (memoria del proyecto: 2–4 commits agrupados por fase, con IDs de tarea):
`feat(performance): add load test environment and baseline report (T001-T004, T012-T018)`,
`feat(catalog): cache public catalog reads with post-commit invalidation (T005-T011, T019-T032)`,
`perf(persistence): review indexes against load-test queries (T033-T037)`,
`docs(performance): record final load test report (T038-T042)`.

## Notes

- `[P]` = archivos distintos y sin dependencias pendientes.
- Verificar que cada `[TEST]` falla antes de implementar.
- Detenerse en cada checkpoint y ejecutar `./mvnw -B verify`.
- La carga completa de la semilla MUST pasar antes de cada commit que toque `V15`.
- La prueba de carga **nunca** corre en `verify`; sus resultados viven en `docs/performance.md`, no en tests.

## Notas de implementación

- **T001**: Gatling `3.16.0` y `gatling-maven-plugin` `4.21.12` (publicadas hace más de 2 semanas; Caffeine la fija el BOM de Boot).
  `./mvnw -B verify` en verde tras la Fase 1: 2153 tests, 0 fallos.
- **T004**: `CacheProperties` valida en el constructor del record (como `RateLimitProperties`) en lugar de
  `@Validated` + `@DurationMin`. Comprobado a mano: `MANGATECA_CACHE_TIME_TO_LIVE=0s` impide arrancar.
- **T013**: el stock inicial es de 100.000 unidades por producto (no 1.000.000): `stock_movements_delta_ck` limita
  cada movimiento a ±100.000 y la cantidad debe ser la suma de los movimientos. Carga en ~2 s.
- **T015**: Gatling 3.16 no permite mezclar `nothingFor` con inyección cerrada, así que calentamiento y ventana medida son
  una sola población cerrada; el grupo raíz (`warmup` o `browse`/`purchase`) lo decide el tiempo transcurrido
  (`before()` fija el instante). Para `cart-not-purchasable` (stock agotado entre agregar y crear la orden) se
  acepta también como `409` esperado.
- **T016/T017**: la consola de Gatling no imprime «started» y 3.16 ya no escribe `js/stats.json`: `run.sh` detecta el
  arranque con el primer bloque `5s elapsed` y el p95 de `browse` sale de `load-test/report-tables.py`, que lee las
  tablas de las páginas HTML del informe. Sin perfil `dev` la app exige CORS `https` y claves JWT, así que el
  entorno de carga usa `spring-boot:run` (perfil `dev`) con `MANGATECA_SEED_ENABLED=false`.
- **Fases 2, 4, 5 y 6** (T005–T011, T019–T031): `./mvnw -B verify` en verde con 2178 tests (incluye `ModularityTests`,
  `OpenApiContractIT`, `SeedDataIT`). Los tests de generación y de IT nuevos pasan; se comprobó que detectan fallos
  quitando a propósito `invalidateAfterCommit()` de `ProductAdminService.changeStatus` (2 fallos en `CatalogCacheIT`).
  `CatalogReads` también cachea las páginas de series (`seriesPage`) en `catalog.classification-pages` con `tipo = SERIES`.
  Sustituyen a los servicios de consulta en los controladores; los `@WebMvcTest` mockean `CatalogReads` con vistas
  construidas por `CatalogViews` (helper de test que usa el mismo `CatalogViewMapperImpl`).
  T031 no hizo falta: T030 confirmó que los customizers registran las seis cachés antes de enlazar las métricas.
- Las invalidaciones se llaman al empezar cada método de escritura (no «tras validar»): da igual, porque
  `invalidateAfterCommit()` solo incrementa en `afterCommit` y una excepción revierte la transacción.
- **Fase 7 y 8** (T033–T037): hipótesis de R11 verificadas con `EXPLAIN (ANALYZE, BUFFERS)` y pg_stat_statements.
  Confirmadas: `products.publisher_id` (se sustituye el parcial por uno completo), y las nuevas por evidencia de volumen:
  `products_status_created_idx`, `refresh_tokens_replaced_by_idx` y `reviews_hidden_created_idx`. **No** confirmadas:
  `products_pub_created_idx` (ya retirado en V4), `products_pub_type_idx` (se mantiene: evita un Seq Scan en el `count`),
  `refunds.order_id` (ya cubierto por `refunds_order_uk`), `order_lines.product_id` (ninguna consulta filtra por él) y el
  solapamiento de `reviews_product_created_idx` (necesario con productos muy reseñados). La comprobación de redundancia
  de `IndexReviewMigrationIT` solo marca índices no únicos cubiertos por otro (mismas columnas iniciales y predicado).
  T037: `SeedDataIT` (semilla V1–V8 sobre V1–V15) en verde; la semilla y `docs/seed-data.md` no cambian.
- **T038–T040**: informe final con la caché activa y `V15`: ambas ejecuciones terminan con código 0 (SC-001–SC-004, SC-008,
  SC-009). T039: sin los límites elevados la prueba termina con código 1 y 64,5 % de `429`. T040 (SC-006): p95 ≤ 92 ms en
  `list`, `filter` y `search` con un cliente y sin caché. Las «llamadas a la base» de `pg_stat_statements` (`track = all`)
  incluyen las sentencias internas de `catalog_normalize` (`unaccent`); se midieron igual en la referencia y en el final.
- **T041**: `OpenApiContractIT` en verde sin cambios (el OpenAPI no cambia) y `./mvnw -B dependency-check:check`
  termina con BUILD SUCCESS (ningún CVSS ≥ 7 con Gatling en scope `test` ni Caffeine); sin supresiones nuevas.
- **T042**: quickstart §2 (perfil `dev`, base descartable de `load-test/compose.yaml` con semilla): dos lecturas
  idénticas, `cache_gets_total` con 1 `miss` y 1 `hit` en `catalog.product-pages` y, tras subir el precio de un
  producto como administrador, la primera lectura devuelve el precio nuevo (12.990 → 13.990). **Observación ajena a la
  feature**: arrancar con la base de desarrollo del `compose.yaml` raíz (ya existente en este equipo) falla al aplicar la
  semilla `V7__reviews.sql` con «seed invariant order-stock violated by orders 5eed0000-0008-…-000000000006»; la causa
  no se investigó (la suite y `SeedDataIT` sobre una base nueva pasan y la semilla no cambió en esta feature). La base de
  desarrollo no se modificó salvo por la migración V15 que Flyway aplicó al arrancar.

## Phase 10: Convergence

- [X] T043 Ampliar `src/test/java/com/mangateca/api/catalog/CatalogCacheIT.java`: con las lecturas en caché, crear un producto y eliminar un borrador por la API de administración, y eliminar un autor, una editorial y una serie sin uso, comprobando en cada caso que la lectura pública siguiente vuelve a consultar la base (generación incrementada) y devuelve el contenido actual per FR-003, FR-010a, US2/AC4 (partial)
- [X] T044 Registrar en `docs/performance.md` §5.2 las consultas frecuentes de carrito, órdenes, pagos e inventario con su `EXPLAIN (ANALYZE, BUFFERS)` y el índice que las sirve, y dar para cada índice con 0 usos en la carga (`orders_status_created_idx`, `orders_created_idx`, `cart_items_product_id_idx`, `refresh_tokens_family_idx`, `shipping_addresses_user_created_idx`) la consulta que lo justifica o retirarlo en una migración nueva con su motivo per FR-016, FR-017, FR-018, US4/AC2-AC3 (partial)
- [X] T045 Eliminar `ProductQueryService.ratingsOf` y la dependencia `ProductRatings` de `ProductQueryService` (ningún código de `src/main` ni de test los usa tras pasar los controladores a `CatalogReads`), o justificar en una nota por qué se conservan, y mantener `./mvnw -B verify` en verde per plan: R2 (unrequested)

- **T043**: `CatalogCacheIT.shouldInvalidateOnCreateAndOnEveryDelete`: crear producto, eliminar borrador, eliminar autor,
  editorial y serie sin uso; en cada caso la generación sube y la lectura siguiente consulta la base. 14 pruebas en verde.
- **T044**: `docs/performance.md` §5.2 (subsección de T044): `EXPLAIN (ANALYZE, BUFFERS)` de 10 consultas frecuentes medido
  tras una simulación de 3 min (3.372 órdenes). Los cinco índices con 0 usos quedan justificados por su consulta; ninguno
  se retira (sin migración nueva). Las órdenes de la simulación quedan todas en `PAID`, por eso `orders_status_created_idx`
  no se usa bajo carga. Base de carga descartada con `down -v`.
- **T045**: `ProductQueryService.ratingsOf` y su dependencia de `ProductRatings` eliminados (también el mock en
  `ProductQueryServiceIT`); las calificaciones solo pasan por `CatalogReads`.
