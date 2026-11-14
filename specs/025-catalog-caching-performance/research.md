# Research: Performance & Caching del catálogo

**Feature**: `025-catalog-caching-performance` | **Fecha**: 2026-11-13 | **Spec**: [spec.md](spec.md)

Cada decisión sigue el formato Decisión / Motivo / Alternativas descartadas.

## R1. Librería de caché acotada

- **Decisión**: abstracción de caché de Spring (`spring-boot-starter-cache`, `@EnableCaching`) con
  Caffeine (`com.github.ben-manes.caffeine:caffeine`, versión gestionada por el BOM de Spring Boot
  4.1.x) como proveedor. ADR-009.
- **Motivo**: FR-009 exige tamaño máximo con descarte de lo menos usado y caducidad por entrada.
  Boot autoconfigura `CaffeineCacheManager`, registra sus métricas (`cache.gets{result}`,
  `cache.evictions`, `cache.size`, etiquetadas solo con el nombre de la caché y del gestor) y ofrece
  `spring.cache.type=none` como interruptor nativo (FR-010b, FR-019, FR-020). `Cache.get(key,
  loader)` de Caffeine es atómico por clave: varias peticiones simultáneas de una página recién
  caducada ejecutan una sola carga (caso borde de la spec).
- **Alternativas descartadas**:
  - `ConcurrentMapCacheManager` (nativo, sin dependencia): no tiene tamaño máximo ni caducidad;
    incumple FR-009.
  - `LinkedHashMap` LRU propio: reimplementa desalojo, caducidad, concurrencia y métricas; más
    código y más riesgo que una dependencia gestionada por Boot.
  - Redis u otra caché externa: un servicio más que desplegar y operar para una sola instancia
    (supuesto de la spec); la red añade latencia a cada acierto.

## R2. Qué se guarda y dónde

- **Decisión**: se guardan **records inmutables de lectura** (vistas), nunca entidades JPA. Una
  fachada nueva **no transaccional**, `catalog.application.CatalogReads`, consulta la caché y, si
  falla, delega en los servicios transaccionales existentes (`ProductQueryService`,
  `ClassificationQueryService`), que no cambian. La fachada convierte las entidades devueltas (ya
  cargadas por sus consultas con `fetch join`/`@EntityGraph`, como hoy hace el mapper web) en
  vistas con un mapper MapStruct de aplicación, y guarda las vistas.
- **Motivo**: un acierto no debe tocar la base de datos (SC-003). Si la consulta a la caché ocurre
  dentro de un método `@Transactional`, `JpaTransactionManager` toma una conexión y abre y cierra una
  transacción en cada petición aunque la respuesta salga de la caché. Las entidades son mutables y
  ligadas a Hibernate: compartirlas entre hilos es inseguro.
- **Alternativas descartadas**:
  - `@Cacheable` sobre los métodos de `ProductQueryService`: corre dentro de la transacción de clase
    (conexión por acierto) y guardaría entidades.
  - Guardar las respuestas HTTP completas en el controlador: incluyen el resumen de calificaciones,
    que cambia por reseñas de clientes; obligaría a invalidar todos los listados en cada reseña (R4).

## R3. Invalidación inmediata sin carreras (FR-003, FR-004)

- **Decisión**: **claves con generación**. Cada grupo de cachés (catálogo y calificaciones) tiene un
  contador en memoria (`AtomicLong`). La clave de cada entrada es `(generación, petición
  normalizada)`. La lectura toma la generación **antes** de consultar la base de datos. Toda escritura
  registra, con `TransactionSynchronizationManager`, un `afterCommit` que incrementa la generación
  de su grupo; si la transacción se revierte, no incrementa (FR-004). Las entradas de generaciones
  antiguas nunca se vuelven a leer y salen por tamaño o caducidad.
- **Motivo**: con `evict`/`clear` tras el commit, una lectura que empezó antes del cambio puede
  guardar el dato viejo **después** del borrado y servirlo hasta que caduque; incumple FR-003. Con
  la generación, esa lectura guarda bajo la generación vieja, que ninguna lectura posterior usa. El
  incremento ocurre antes de que la petición de administración responda, así que toda lectura que
  empieza después ve el cambio.
- **Alternativas descartadas**:
  - `evict`/`clear` tras el commit: carrera descrita arriba.
  - Invalidación por producto (índice de qué páginas contienen qué producto): mucho más código para
    cambios del administrador que ocurren pocas veces al día; un cambio de producto también altera
    menús de filtros y volúmenes.
  - Solo caducidad corta (p. ej. 30 s): incumple FR-003.
- **Coste aceptado**: un cambio del administrador invalida **todo** el grupo de catálogo; tras él, la
  caché se vuelve a llenar. Es el comportamiento buscado para cambios poco frecuentes.

## R4. Resumen de calificaciones

- **Decisión**: el resumen se guarda **aparte, por producto**, dentro del módulo `review`, que es
  quien implementa el puerto `catalog.ProductRatings` y quien sabe cuándo cambian sus datos.
  `ReviewProductRatings` pasa a ser una fachada no transaccional con caché por producto (generación
  propia del grupo de calificaciones); los faltantes se piden en una sola consulta por lote a un
  componente transaccional nuevo (`RatingCounts`, `@Transactional(readOnly = true)`). Un producto
  sin reseñas visibles se guarda como resumen vacío. `ReviewAuthorService` (crear, editar, borrar)
  y `ReviewModerationService.changeStatus` incrementan la generación de calificaciones tras el
  commit.
- **Motivo**: las reseñas las escriben clientes con más frecuencia que el administrador cambia el
  catálogo. Separarlas evita vaciar los listados en cada reseña. El catálogo sigue sin depender de
  `review` (sin ciclos en Modulith). El resumen solo depende del estado de la reseña (consulta
  `countVisibleByProductIdIn`), no de usuarios ni productos.
- **Alternativas descartadas**:
  - Evento público de `review` escuchado por `catalog`: `catalog` pasaría a depender de `review`, que
    ya depende de `catalog` (ciclo).
  - Evento en la raíz de `catalog` publicado por `review`: funciona, pero acopla la invalidación del
    catálogo a un evento que solo existe para la caché, y con el registro de publicaciones de
    Modulith añade una fila por reseña.
  - Calcular el resumen siempre en vivo: una consulta por petición de listado o detalle; no cumpliría
    SC-003.

## R5. Generación compartida o duplicada

- **Decisión**: una clase pequeña por módulo (`catalog.application.CatalogCache`,
  `review.application.RatingCache`), cada una con su generación y su acceso a `CacheManager`.
- **Motivo**: `platform` no es dependencia permitida de `review` y ningún módulo depende hoy de
  `platform`. Extraerla obligaría a cambiar `allowedDependencies` y a publicar API en `platform` por
  unas 30 líneas.
- **Alternativa descartada**: utilidad compartida en `platform` (cambia límites de módulos, VII).

## R6. Cachés, tamaños y caducidad máxima (pendiente de clarify, FR-009)

- **Decisión**:

  | Caché (`cache` en métricas) | Contenido | Máx. entradas |
  |-----------------------------|-----------|---------------|
  | `catalog.product-pages` | Página de productos por criterios, orden, página y tamaño normalizados | 2.000 |
  | `catalog.product-details` | Detalle de producto por ID | 10.000 |
  | `catalog.series-volumes` | Página de volúmenes por serie | 2.000 |
  | `catalog.series-details` | Detalle de serie por ID | 2.000 |
  | `catalog.classification-pages` | Páginas de géneros, autores, editoriales y series | 500 |
  | `review.product-ratings` | Resumen de calificaciones por producto | 20.000 |

  **Caducidad máxima por entrada: 10 minutos desde su escritura** (`expireAfterWrite`), configurable
  con `mangateca.cache.time-to-live` (por defecto `10m`). Tamaños fijos en código. Todas con
  `recordStats()`. Al llegar al tamaño máximo, Caffeine descarta con W-TinyLFU (frecuencia y recencia
  aproximadas), que cumple «descartar primero lo menos usado» de FR-009 sin ser un LRU estricto.
- **Motivo**: la frescura la da la generación (R3); la caducidad solo acota memoria y protege ante
  escrituras directas en la base de datos (semilla, operaciones manuales). 10 minutos dejan la caché
  útil durante la prueba de 10 minutos tras el calentamiento. Con páginas de 20 elementos (~10 KB por
  página de listado) el total ronda las decenas de MB.
- **Alternativas descartadas**: un único `spring.cache.caffeine.spec` para todas (un tamaño único o
  desperdicia memoria en páginas o se queda corto en detalles); tamaños configurables (nadie los
  pide, VII).

## R7. Interruptor y tests (FR-010a, FR-010b)

- **Decisión**: `spring.cache.type=none` desactiva la caché (Boot usa `NoOpCacheManager`; la
  fachada siempre carga). Activada por defecto. En `application-test.yaml` queda **desactivada** para
  la suite existente, cuyos tests insertan datos por SQL directo entre peticiones; los tests de
  caché (`CatalogCacheIT`, `ProductRatingsCacheIT`) la activan con
  `@TestPropertySource(properties = "spring.cache.type=caffeine")`.
- **Motivo**: sin esto, los datos insertados por `JdbcClient` en tests existentes no invalidan la
  caché y los tests compartirían respuestas viejas entre métodos.
- **Alternativa descartada**: limpiar la caché en cada test existente (toca decenas de clases).

## R8. Herramienta de la prueba de carga (pendiente de clarify)

- **Decisión**: **Gatling** con su DSL de Java: `io.gatling.highcharts:gatling-charts-highcharts`
  (scope `test`) y `io.gatling:gatling-maven-plugin` **sin ejecuciones enlazadas** (como
  `dependency-check-maven`, ADR-008): no corre en `./mvnw verify`, se lanza con
  `./mvnw gatling:test`. Versiones fijadas en propiedades del `pom.xml`. ADR-010.
- **Motivo**: Java (mismo lenguaje del proyecto, mismo build), soporta JDK 11–25, informe HTML con
  percentiles por petición, aserciones que hacen fallar la ejecución (FR-013), mezcla de escenarios
  con proporciones y llegada de usuarios configurables (FR-012), licencia Apache 2.0.
- **Alternativas descartadas**:
  - k6: scripts en JavaScript y un binario fuera del build; licencia AGPL.
  - JMeter: planes en XML difíciles de revisar en un PR.
  - Arnés propio con `HttpClient` e hilos virtuales (sin dependencia): habría que construir mezcla,
    rampas, percentiles, informe y aserciones, y medir bien bajo carga (omisión coordinada) es
    precisamente lo difícil.
- **Riesgo**: el escaneo de dependencias (ADR-008, CVSS ≥ 7) también analiza dependencias de test;
  si Gatling arrastra una vulnerable, se resuelve fijando versión o con supresión justificada.

## R9. Entorno y datos de la prueba de carga (FR-011, FR-014)

- **Decisión**: directorio `load-test/` en la raíz:
  - `compose.yaml` propio: PostgreSQL 18 en `tmpfs` (descartable con `docker compose down`),
    puerto fijo local y `shared_preload_libraries=pg_stat_statements` (cuenta consultas para
    SC-004 y localiza consultas frecuentes para R11).
  - `data/load-data.sql`: genera con `generate_series` 10.000 productos publicados (más 500 en
    borrador y despublicados), 2.000 autores, 30 géneros, 50 editoriales, 1.000 series, niveles de
    stock con su movimiento inicial coherente (20 productos «escasos» con 5 unidades), 2.000
    clientes con dirección (contraseña de la semilla, `Mangateca2026!`, mismo hash) y 100.000
    reseñas visibles. Se ejecuta tras arrancar la app (Flyway) y antes de cualquier lectura.
  - `verify-stock.sql`: comprueba SC-009 (cantidad ≥ 0 y igual a la suma de movimientos; vendidas +
    reservadas ≤ stock inicial).
  - La app corre sin perfil `dev` (sin semilla) apuntando a esa base, con
    `MANGATECA_RATE_LIMIT_GENERAL_REQUESTS_PER_MINUTE=1000000` y
    `MANGATECA_RATE_LIMIT_AUTH_REQUESTS_PER_MINUTE=100000` (clarify Q2) y la credencial del
    recolector para leer las métricas de caché.
- **Motivo**: aislamiento total de la semilla funcional; reinicio en segundos; el volumen sigue
  los 10.000 productos de la feature 003.
- **Alternativas descartadas**: añadir el volumen a la semilla (rompe FR-014 y ralentiza el
  arranque dev); generarlo por la API (minutos de peticiones y depende de los límites).

## R10. Simulación (FR-012, FR-013)

- **Decisión**: una simulación `CatalogAndPurchaseSimulation` con dos escenarios:
  - **Navegación** (80 % de los visitantes por defecto): listado con orden y página, filtros
    (género, autor, editorial, tipo, precio), búsquedas, detalle, serie y volúmenes, menús de
    filtros; pausas cortas entre pasos.
  - **Distribución de popularidad**: el 80 % de las peticiones de navegación salen de un **conjunto
    popular** fijo (3 primeras páginas del listado por orden, 20 combinaciones de filtros, 10
    términos de búsqueda, productos 1–500, series 1–50 y los cuatro menús en su página 0) y el 20 %
    de una **cola larga** uniforme (cualquier producto, serie, página, filtro o término de una lista
    de 200). Una tienda real concentra las visitas en novedades y títulos populares; una elección
    uniforme sobre 10.000 productos casi no repetiría lecturas en 10 minutos y haría inalcanzable
    SC-003, y elegirla a mano sin fijarla permitiría forzar el resultado. La misma distribución, con
    semilla fija (`seed`), se usa en la referencia y en el informe final.
  - **Compra** (20 %): login de un cliente distinto, vaciar el carrito, añadir 1–2 productos (con
    probabilidad 0,3 de uno escaso), leer el total del carrito, `POST /api/v1/orders`
    (`PlaceOrderRequest`: `expectedTotal` y `shippingAddress` en el cuerpo) y
    `POST /api/v1/orders/{id}/payments` (`PayOrderRequest`, `paymentToken` distinto de
    `tok_declined`). Un `409` es resultado esperado **solo** con `type`
    `urn:mangateca:problem:cart-insufficient-stock`, `…:product-out-of-stock` o
    `…:insufficient-stock` (US3-5); cualquier otro `409` es fallo.
  - Parámetros por propiedades del sistema: `users` (100), `duration` (10 min), `rampUp`, `buyers`
    (0.2), `baseUrl`, `seed`. Calentamiento de 1 minuto excluido de las aserciones mediante un grupo
    propio.
  - **Grupos por petición**: en Gatling, una aserción sobre un grupo mide el *cumulated response
    time* de cada ejecución del grupo (la suma de sus peticiones, sin pausas), no cada petición
    (documentación de Gatling, «Assertions > Scope»). Cada petición va en su propia ejecución del
    grupo (`browse`, `browse/repeat` para el conjunto popular, `purchase`), de modo que los
    percentiles del grupo son percentiles por petición, como piden SC-001, SC-003 y SC-008.
  - Aserciones: `browse` p95 < 300 ms y p99 < 800 ms (SC-001); `browse/repeat` p95 < 50 ms (SC-003);
    `purchase` p95 < 1 s (SC-008); errores < 0,1 % y ningún 5xx (SC-002).
  - **Orden única** `load-test/run.sh` (FR-011): comprueba que la app apunta a la base de carga
    (`totalElements = 10000`) y que la credencial de métricas funciona, lanza Gatling, **tras el
    calentamiento** reinicia `pg_stat_statements` y toma las métricas, calcula la tasa de acierto
    agregada, las llamadas a la base y el p95 de `browse` de la ventana, ejecuta `verify-stock.sql` y,
    con `BASELINE=<summary.txt>`, compara con la referencia. Termina en fallo si falla cualquiera de
    estos controles, así que todos los objetivos que mide la prueba de carga (SC-001–SC-004, SC-008,
    SC-009) hacen fallar la ejecución (FR-013, FR-014a).
  - **Productos pedidos**: solo publicados (n = 1–10.000 de `load-data.sql`); un 404 contaría como
    error en SC-002. Las series del conjunto popular (1–50) tienen volúmenes publicados.
  - **Arranque contra la base de carga**: sin perfil `dev`, con `SPRING_DOCKER_COMPOSE_ENABLED=false`
    (`spring-boot-docker-compose` está en el classpath y, con `spring-boot:run`, levantaría la base de
    desarrollo) y `SPRING_DATASOURCE_*` hacia el puerto 5433.
- **Motivo**: cubre los dos recorridos de clarify Q1 y deja los objetivos en el código de la
  simulación y del script, de modo que la ejecución falla si no se cumplen.

## R11. Revisión de índices (FR-016–FR-018)

- **Decisión**: método:
  1. Con el volumen cargado y tras una ejecución de la prueba, extraer de `pg_stat_statements` las
     consultas por llamadas y tiempo total; añadir las consultas frecuentes de los demás módulos
     (administración, informes, lista de deseos, auditoría) leyendo sus repositorios.
  2. `EXPLAIN (ANALYZE, BUFFERS)` de cada una; un recorrido secuencial sobre tabla > 10.000 filas con
     filtro selectivo es hallazgo (SC-007).
  3. `pg_stat_user_indexes` + definiciones para detectar índices sin uso o cubiertos por otro.
  4. Cambios en **una** migración nueva `V15__index_review.sql` (transaccional; la app aún no tiene
     producción) y resultado en `docs/performance.md`.
- **Hipótesis a verificar** (inventario de V1–V14; no son decisiones):
  - `products_pub_created_idx (created_at, id) WHERE PUBLISHED`: el catálogo público ordena por
    `first_published_at` (feature 003, FR-015) y la administración no filtra por publicado; posible
    índice sin uso.
  - `products_pub_type_idx (type) WHERE PUBLISHED`: tres valores posibles, poco selectivo; posible
    sin uso.
  - `products.publisher_id` solo indexado para publicados: comprobar el «en uso» al borrar una
    editorial y el listado de administración por editorial.
  - Claves foráneas sin índice: `refunds.order_id`, `refresh_tokens.replaced_by`,
    `order_lines.product_id` (informe de más vendidos, compras recibidas por producto).
  - `reviews_product_created_idx` y `reviews_product_rating_visible_idx`: comprobar solapamiento.
  - Nunca se retiran índices de clave primaria ni de unicidad (clarify Q4).
- **Motivo**: decisiones con evidencia del volumen real; un cambio de esquema versionado y
  documentado.

## R12. Medición de SC-003 y SC-004

- **Decisión**:
  - **SC-003**: la proporción de lecturas servidas sin consultar la base se mide como la **tasa de
    acierto agregada** de las seis cachés en la ventana: Σ`cache_gets_total{result="hit"}` /
    Σ(`hit` + `miss`), sumando `catalog.*` y `review.product-ratings` (una lectura de detalle o de
    listado consulta las dos). Es la definición operativa: un acierto en ambas cachés es una petición
    sin consultas. Se exige ≥ 80 % junto con el p95 < 50 ms del grupo `browse/repeat`.
  - **SC-004**: se compara en ejecuciones **solo de navegación** (`-Dbuyers=0`) de la referencia
    (`spring.cache.type=none`, antes de `V15`) y del final. Así las llamadas de `pg_stat_statements`
    (total de `calls` tras `pg_stat_statements_reset()`, sin las sentencias de la propia extensión ni
    de Flyway) son solo de la mezcla de lectura del catálogo, sin las consultas de la compra. El p95
    de navegación de SC-004 sale de esas mismas ejecuciones.
  - **SC-006**: ejecución con `-Dusers=1 -Dbuyers=0` (un cliente, peticiones secuenciales, como en la
    feature 003) con caché desactivada y `V15`; p95 de `list`, `filter` y `search` < 500 ms. No existe
    un IT de rendimiento de 003 que lo cubra.
- **Orden obligatorio**: la prueba de carga y sus datos se construyen **antes** que la caché y los
  índices, para obtener el informe de referencia sobre el código actual (FR-015).

## R13. Semilla funcional

- **Decisión**: sin cambios en `db/seed` ni en `docs/seed-data.md`: la feature no añade entidades,
  estados, motivos ni invariantes. `V15` solo cambia índices; la carga completa de la semilla
  (`SeedDataIT`) MUST seguir pasando. El volumen de carga vive en `load-test/`, fuera de la semilla.

## R14. Documentación

- **Decisión**: `docs/performance.md` nuevo con: cómo preparar y lanzar la prueba, valores del
  límite usados, tabla de informes (referencia y final, por tipo de petición), cómo leer las
  métricas de caché, cómo desactivar la caché, y la revisión de índices por tabla (FR-018).
  `README.md` enlaza el documento. `docs/observability.md` añade las métricas de caché.
