# ADR-016: Coordinación entre instancias (Redis y ShedLock)

- **Estado**: Aceptado (feature 032)
- **Fecha**: 2026-11-14

## Contexto y problema

Con varias réplicas de la aplicación detrás de un balanceador (US2, FR-010..FR-021), la caché local de catálogo/calificaciones (`AtomicLong` en JVM, ADR-009), los contadores en memoria de límite de peticiones (`ConcurrentHashMap`, feature 020), las tareas `@Scheduled` sin bloqueo y la republicación de eventos de Spring Modulith al arrancar (`republish-outstanding-events-on-restart: true`) producen lecturas obsoletas, cuotas multiplicadas por N, ejecuciones concurrentes o duplicadas y doble procesamiento de eventos. La feature requiere además degradar limpiamente si Redis cae (lecturas desde BD sin caché, límite por instancia en todas las cuotas, readiness `UP`) y evitar depender de relojes locales desalineados para los bloqueos de tareas.

## Alternativas consideradas

- **Caché (`R4`)**:
  - *`RedisCacheManager` con valores serializados en Redis*: exige serializar vistas genéricas (`CatalogPage<ProductCard>`) y claves con `Sort`, versionar formatos en despliegues escalonados y pagar red + deserialización en cada acierto para mejorar una tasa de aciertos que la spec no exige. Descartado.
  - *Invalidación por Redis Pub/Sub*: la entrega no es garantizada; un mensaje perdido deja entradas obsoletas indefinidamente, violando FR-010. Descartado.
  - *TTL corto sin invalidación*: incumple FR-010 tras confirmarse un cambio. Descartado.
- **Límite de peticiones (`R5`)**:
  - *Bucket4j con Redis*: añade una dependencia nueva y cambia el algoritmo de ventana deslizante exacta a *token bucket* con otra semántica de `Retry-After` (FR-012 prohíbe cambiar el comportamiento). Descartado.
  - *Ventana fija con `INCR`/`EXPIRE`*: permite hasta `2N` peticiones en el borde de la ventana, alterando la política de 020. Descartado.
- **Degradación (`R6`)**:
  - *Resilience4j*: dependencia adicional para un interruptor simple de dos estados (`UP`/`DOWN`). Descartado.
  - *Capturar excepciones por separado en cada uso*: no garantiza transición única de log/métrica ni recuperación coordinada de cachés. Descartado.
- **Tareas programadas (`R7`)**:
  - *`shedlock-provider-redis`*: acoplaría todas las tareas programadas a Redis cuando PostgreSQL ya es compartido y obligatorio para el negocio. Descartado.
  - *`pg_try_advisory_lock` manual*: los bloqueos de sesión dependen de la conexión del pool y carecen de `lockAtMostFor` ante instancias colgadas. Descartado.
  - *Elección de líder*: introduce coordinación adicional innecesaria frente a bloqueos por tarea en BD. Descartado.
- **Republicación de eventos (`R8`)**:
  - *Mantener `republish-outstanding-events-on-restart: true` bajo bloqueo*: reenvía `IncompleteEventPublications` incluyendo publicaciones `PROCESSING` activas en otra instancia, provocando doble procesamiento. Descartado.

## Decisión

1. **Almacén compartido (`org.springframework.boot:spring-boot-starter-data-redis`, cliente Lettuce)**:
   - **Necesidad**: compartir el contador de generación de caché y la ventana deslizante exacta de límite de peticiones entre instancias.
   - **Alternativa nativa**: `ConcurrentHashMap` / `AtomicLong` en JVM solo coordinan una instancia; PostgreSQL para cada lectura cacheada o cada petición HTTP introduciría contención transaccional innecesaria frente a Redis.
   - **Mantenimiento y licencia**: starter oficial gestionado por el BOM de Spring Boot `4.1.2` (Lettuce incluido); licencia **Apache-2.0**.
   - **Compatibilidad**: compatible con Java 25 y Spring Boot 4.1.x.
   - **Generaciones (`SharedGenerations` en paquete raíz `platform`)**: claves `mangateca:cache:generation:catalog` y `mangateca:cache:generation:ratings`. Lectura vía `GET` (si falta, un script Lua la inicializa atómicamente con `redis.call('TIME')` en microsegundos); invalidación vía `INCR` en `afterCommit`. `CatalogCache` y `RatingCache` conservan sus entradas locales Caffeine bajo `CacheKey(generation, request)`.
   - **Cuota conjunta (`SharedRateLimiter`)**: script Lua atómico sobre sorted set `mangateca:ratelimit:{quota}:{sha256Hex(clientKey)}` usando `redis.call('TIME')`, `ZREMRANGEBYSCORE`, `ZCARD`, `ZADD` y `PEXPIRE`, con `Retry-After` en segundos enteros (`>= 1`). Compone el `RateLimiter` existente como respaldo por instancia.
2. **Degradación y recuperación (`SharedStoreAvailability`)**:
   - Estados `UP`/`DOWN`; ante `RedisConnectionFailureException`, `RedisSystemException` o `QueryTimeoutException` pasa a `DOWN`, deja de tocar Redis hasta `retryAt` (`último fallo + 5s`) y entonces permite una prueba única; Lettuce usa `disconnectedBehavior(REJECT_COMMANDS)` y timeouts cortos (`250ms` comando, `500ms` conexión). `management.health.redis.enabled: false` mantiene la readiness `UP`.
   - Al recuperar, ejecuta los ganchos registrados (vaciar cachés Caffeine locales) antes de aplicar los `INCR` pendientes. Emite una `WARN` y una métrica por transición (`mangateca.shared_store.available`, `transitions`, `failures`).
   - Redis es obligatorio en todos los entornos (FR-012a) y requiere contraseña fuera de `dev` (FR-012b).
3. **Bloqueos de tareas (`net.javacrumbs.shedlock:shedlock-spring` y `shedlock-provider-jdbc-template`, línea `7.x`)**:
   - **Necesidad**: garantizar ejecución única entre instancias y evitar solapamientos en tareas `@Scheduled` con un plazo máximo de recuperación ante caídas.
   - **Alternativa nativa**: `@Scheduled` de Spring no coordina nodos distintos ni persiste bloqueos temporales.
   - **Mantenimiento y licencia**: proyecto activo (`7.10.1` / `7.11.0`); licencia **Apache-2.0**.
   - **Compatibilidad**: la línea `7.x` soporta Spring Framework 7.0, Spring Boot 4.x y Java 17+ (Java 25).
   - **Configuración**: tabla `shedlock` (`V21__scheduler_lock.sql`), `@EnableSchedulerLock(defaultLockAtMostFor = "PT10M")` en modo `PROXY_METHOD` (evitando el deprecado `PROXY_SCHEDULER`), `JdbcTemplateLockProvider` con `usingDbTime()` (reloj de PostgreSQL), decorado por `MeteredLockProvider` para `mangateca.scheduler.skipped{task}`.
4. **Eventos entre instancias**: se desactiva `spring.modulith.events.republish-outstanding-events-on-restart: false`, se configura el monitor de antigüedad de Modulith 2.1 (`published: PT5M`, `processing: PT10M`, `resubmitted: PT10M`) y se introduce `EventPublicationResubmissionJob` bajo bloqueo ShedLock llamando a `FailedEventPublications.resubmit(...)` con `minAge = PT1M` y tope `max-attempts` (`5` por defecto).

## Consecuencias

- Ninguna instancia sirve datos obsoletos de catálogo/calificaciones tras un commit ni durante la recuperación de Redis; con Redis caído, cada instancia lee de PostgreSQL y aplica sus cuotas localmente sin devolver `503`.
- Todas las tareas mutadoras (`order-expiration`, `payment-idempotency-cleanup`, `refresh-token-cleanup`, `abandoned-cart-cleanup`, `event-publication-cleanup`, `event-publication-resubmission`) quedan serializadas por PostgreSQL; `EventPublicationMetrics.refresh` sigue sin bloqueo y se agrega con `max()`.
- El escaneo de dependencias (ADR-008) cubre `spring-boot-starter-data-redis` (Lettuce) y ShedLock `7.x`.
