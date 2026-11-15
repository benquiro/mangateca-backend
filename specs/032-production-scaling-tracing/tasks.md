---
description: "Task list for 032-production-scaling-tracing"
---

# Tasks: Production Packaging, Horizontal Scaling and Distributed Tracing

**Input**: Design documents from `/specs/032-production-scaling-tracing/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/configuration.md](contracts/configuration.md),
[contracts/observability.md](contracts/observability.md), [quickstart.md](quickstart.md)

**Constitución**: v8.0.0 (sin enmiendas)

## Reglas de esta lista

- **Tests (Principio VI)**: solo los que fija el plan (quickstart §1), más `MultiInstanceSessionIT` para US2-7 /
  FR-019, que ninguna otra prueba cubre. Sin tests de getters, propiedades ni configuración trivial. Sin objetivo de
  cobertura.
- **Ya existen** y MUST seguir en verde en cada checkpoint: `ModularityTests`, `ApiApplicationTests`, `SeedDataIT`,
  `SchemaDriftIT`, `OpenApiContractIT`, `RateLimitIT`, `RateLimiterTests`, `TrustedProxyIT`,
  `UntrustedForwardedHeadersIT`, `HealthProbesIT`, `CorrelationIdIT`, `ObservabilityPrivacyIT`, `MetricsEndpointIT`.
  `EventRepublicationIT` prueba la republicación al arrancar, que esta feature retira (R8): T025 lo sustituye.
- **Test-first**: dentro de cada fase, las tareas `[TEST]` van antes que la implementación que cubren y deben fallar
  (o no compilar) hasta que exista.
- **Perfil `test`**: la caché está apagada (`spring.cache.type: none`) y las tareas programadas también. Las ITs que
  prueban caché o tareas MUST activarlas con propiedades propias de la prueba, sin cambiar `application-test.yaml`.
- **Redis obligatorio** (FR-012a): desde T004 todo contexto de Spring necesita Redis; T006 lo da a todas las pruebas.
- **Higiene**: ningún log, mensaje de arranque, métrica ni atributo de traza incluye contraseñas, tokens, correos,
  direcciones IP ni valores de parámetros.
- **Ubicación de `SharedGenerations`**: paquete raíz `platform` (API pública del módulo, plan.md · Constitution
  Check I), no `platform.sharedstore` como dice research R4.

## Format: `- [ ] [ID] [P?] [USn?] [Tipo] Descripción — ruta(s) — requisito / escenario`

- **[P]**: no comparte archivos con otra `[P]` de la misma fase y puede ir en paralelo con ellas una vez cumplidas sus
  dependencias. **Nunca** en tareas que tocan `pom.xml`, `application.yaml`, `compose.yaml` o
  `deploy/compose.production.yaml` (compartidos entre fases).
- **[USn]**: historia de `spec.md` (US1 imagen, US2 varias instancias, US3 trazas).
- **Tipo**: `[TEST]`, `[CODE]`, `[MIGRATION]`, `[INFRA]` o `[DOC]`.
- «**Modifica (NNN)**» marca un archivo existente de la feature NNN.
- Abreviaturas de ruta: `api/` = `src/main/java/com/mangateca/api/`; `platform/` = `api/platform/`;
  `tapi/` = `src/test/java/com/mangateca/api/`; `tplatform/` = `tapi/platform/`; `res/` = `src/main/resources/`.

---

## Phase 1: Setup (ADR, Redis en desarrollo y en pruebas)

**Purpose**: justificar las dependencias nuevas (Constitución III) y dar Redis a todos los entornos antes de que la
aplicación lo exija.

- [X] T001 [P] [DOC] ADR-015: `Dockerfile` multi-etapa sobre `eclipse-temurin:25-jdk`/`25-jre`, usuario `10001`,
  sonda con `bash` y `/dev/tcp` (la base no trae `curl` ni `wget`), perfil Maven `container-image` sin `db/seed/**`,
  descartes (`spring-boot:build-image`, jar construido fuera, `distroless`) y AOT cache pospuesta — 
  `docs/adr/ADR-015-container-image.md` — FR-001, FR-033, R1
- [X] T002 [P] [DOC] ADR-016: `spring-boot-starter-data-redis` (Lettuce) para generación de caché y cuota,
  degradación con `SharedStoreAvailability`, ShedLock 7.x con JDBC y `usingDbTime()`, salida de
  `republish-outstanding-events-on-restart`; para cada dependencia: necesidad, alternativa nativa, mantenimiento,
  licencia Apache-2.0, compatibilidad Java 25 / Boot 4; descartes de R4–R8 (`RedisCacheManager`, pub/sub, Bucket4j,
  ventana fija, Resilience4j, `shedlock-provider-redis`, advisory locks, líder) —
  `docs/adr/ADR-016-multi-instance-coordination.md` — FR-033, R4–R8
- [X] T003 [P] [DOC] ADR-017: `spring-boot-starter-opentelemetry`, `net.ttddyy.observation:datasource-micrometer-spring-boot`
  2.2.x, `io.opentelemetry:opentelemetry-sdk-testing` (solo pruebas, versión del BOM de Boot) y Grafana Tempo;
  descartes (agente Java, Jaeger, recolector OTel local, `SpanExporter` decorador) —
  `docs/adr/ADR-017-distributed-tracing.md` — FR-033, R11
- [X] T004 [CODE] Añadir `org.springframework.boot:spring-boot-starter-data-redis` (versión del BOM de Boot) —
  `pom.xml` — R4, R5
- [X] T005 [INFRA] Servicio `redis` (`redis:8`) en `compose.yaml` para el perfil `dev`, sin contraseña (FR-012b solo
  la exige fuera de `dev`), para que Boot Docker Compose cree la conexión de servicio — `compose.yaml` — FR-012a
- [X] T006 [TEST] `TestcontainersConfiguration`: contenedor maestro `redis:8` por JVM (`GenericContainer`,
  `--requirepass <aleatoria>` y `--databases 128`) y bean `RedisConnectionDetails` por contexto con host, puerto,
  contraseña e **índice de base de datos propio**, que avanza con el mismo contador que hoy da `test_N` en
  PostgreSQL, para que ni la caché ni los contadores de cuota se mezclen entre contextos. Sin dependencias de prueba
  nuevas — **Modifica (001)** `tapi/TestcontainersConfiguration.java` — R9

**Checkpoint**: `./mvnw -B verify` en verde con Redis en el contexto.

---

## Phase 2: Foundational (conexión con el almacén compartido)

**Purpose**: Redis obligatorio y protegido en todos los entornos. Bloquea US1 (la imagen documenta y comprueba estas
variables) y US2 (todos los usos de Redis).

**⚠️ CRITICAL**: ninguna historia empieza antes de este checkpoint.

- [X] T007 [TEST] `SharedStoreStartupIT` (contextos con `SpringApplicationBuilder`, sin la conexión de servicio de
  T006): (a) sin `spring.data.redis.host` ni `spring.data.redis.url` → el arranque falla y el mensaje contiene
  `MANGATECA_REDIS_HOST`; (b) con host, sin contraseña y perfil distinto de `dev` → falla y el mensaje contiene
  `MANGATECA_REDIS_PASSWORD`; (c) el mensaje no contiene el valor de ningún secreto configurado en la prueba;
  (d) con la conexión de servicio de T006 la comprobación (a) no aplica y el contexto arranca —
  `tplatform/sharedstore/SharedStoreStartupIT.java` — FR-012a, FR-012b, edge «imagen sin almacén»
- [X] T008 [CODE] Bloque Redis en `application.yaml`: `spring.data.redis.host: ${MANGATECA_REDIS_HOST:}`,
  `port: ${MANGATEca_REDIS_PORT:6379}`, `password: ${MANGATECA_REDIS_PASSWORD:}`,
  `ssl.enabled: ${MANGATECA_REDIS_SSL_ENABLED:false}`, `timeout: 250ms`, `connect-timeout: 500ms`;
  `management.health.redis.enabled: false` (Redis fuera de readiness y de la salud general) —
  **Modifica** `res/application.yaml` — FR-012a, FR-012b, FR-013, R2, R6
- [X] T009 [CODE] `SharedStoreConfiguration`: comprobaciones de arranque (si los `RedisConnectionDetails` vienen de
  propiedades y no hay host ni url → falla nombrando `MANGATECA_REDIS_HOST`; fuera del perfil `dev`, contraseña
  vacía → falla nombrando `MANGATECA_REDIS_PASSWORD`; nunca imprime valores) y
  `LettuceClientConfigurationBuilderCustomizer` con `disconnectedBehavior(REJECT_COMMANDS)`; `package-info.java` del
  subpaquete — `platform/sharedstore/SharedStoreConfiguration.java`, `platform/sharedstore/package-info.java` —
  FR-012a, FR-012b, R2, R6

**Checkpoint**: T007 en verde; `./mvnw -B verify` en verde (incl. `ModularityTests`, `SeedDataIT`).

---

## Phase 3: User Story 1 - Desplegar la aplicación desde una imagen de contenedor (Priority: P1) 🎯 MVP

**Goal**: una imagen reproducible, sin código fuente, semilla ni secretos, configurada solo por entorno, que no corre
como superusuario y se apaga de forma ordenada.

**Independent Test**: quickstart §2: construir la imagen, arrancarla contra una base vacía con las variables de
`docs/deployment.md`, comprobar migraciones, liveness/readiness `UP` y catálogo público; detenerla y comprobar que
termina las peticiones en curso.

### Tests for User Story 1

- [X] T010 [US1] [TEST] `ImageConfigurationContractIT`: arranca el contexto con **solo** las variables de entorno
  que lista `contracts/configuration.md` (nombres exactos de binding relajado), emuladas con un
  `SystemEnvironmentPropertySource` llamado `systemEnvironment` que sustituye al del proceso en un
  `SpringApplicationBuilder` (la prueba no puede cambiar el entorno real), y comprueba que cada una se enlaza a su
  propiedad; `GET /actuator/info` contiene `build.version` y `git.commit.id` y **no** contiene `env`, `os` ni `java`
  — `tplatform/ImageConfigurationContractIT.java` — FR-002, FR-006, US1-2, US1-6

### Implementation for User Story 1

- [X] T011 [US1] [CODE] `server.shutdown: graceful` explícito y
  `spring.lifecycle.timeout-per-shutdown-phase: ${MANGATECA_SHUTDOWN_TIMEOUT:30s}` (el perfil `test` mantiene
  `immediate`); confirmar que `management.info.env/os/java` siguen desactivados — **Modifica** `res/application.yaml`
  — FR-005, FR-006, R3
- [X] T012 [US1] [CODE] Perfil Maven `container-image` que redefine los recursos para excluir `db/seed/**`; el jar
  normal (desarrollo, pruebas, `SeedDataIT`) no cambia. `git-commit-id-maven-plugin` conserva
  `failOnNoGitDirectory=false` — **Modifica** `pom.xml` — FR-001, R1
- [X] T013 [P] [US1] [INFRA] `healthcheck.sh`: `GET /actuator/health/liveness` en `127.0.0.1:8080` solo con `bash` y
  `/dev/tcp`; sale con 0 solo si la respuesta es `200` y contiene `"UP"`, con 1 en cualquier otro caso; ejecutable —
  `docker/healthcheck.sh` — FR-004, R1
- [X] T014 [P] [US1] [INFRA] `.dockerignore`: excluye `target/`, `load-test/`, `observability/`, `docs/`, `specs/`,
  `deploy/`, `*.pem` y `.env*`; **no** excluye `.git/` (la etapa `build` la necesita para el commit) — `.dockerignore`
  — FR-001, R1
- [X] T015 [US1] [INFRA] `Dockerfile` multi-etapa: etapa `build` (`eclipse-temurin:25-jdk`) copia wrapper, `pom.xml`,
  `src/` y `.git/`, ejecuta `./mvnw -B -Pcontainer-image -DskipTests package` y
  `java -Djarmode=tools -jar target/*.jar extract --layers --launcher --destination /extracted`; etapa final
  (`eclipse-temurin:25-jre`) crea el usuario de sistema `mangateca` (UID `10001`), copia las capas `dependencies`,
  `spring-boot-loader`, `snapshot-dependencies` y `application` y `healthcheck.sh` en `/opt/mangateca` (`WORKDIR`),
  etiquetas `org.opencontainers.image.version` y `org.opencontainers.image.revision` (`ARG`), `USER 10001`,
  `EXPOSE 8080`, `HEALTHCHECK CMD ["/opt/mangateca/healthcheck.sh"]` y
  `ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "application.jar"]` en forma exec — `Dockerfile` —
  FR-001, FR-003, FR-004, FR-006, FR-007, US1-1, US1-5
- [X] T016 [US1] [INFRA] Job `image` en CI, en paralelo a los 4 fragmentos de `verify` y sin bloquearlos:
  `docker build -t mangateca-api:ci .` (sin publicar) y humo: (1a) `docker run` con todas las variables obligatorias
  salvo `MANGATECA_REDIS_HOST` → sale con error y el log contiene `MANGATECA_REDIS_HOST`; (1b) con host pero sin
  `MANGATECA_REDIS_PASSWORD` → el log contiene `MANGATECA_REDIS_PASSWORD` y no contiene el valor de ningún secreto
  pasado (las comprobaciones de T009 van antes de conectar a la base de datos o a Redis); (2) `docker inspect` → `User` = `10001` y `HEALTHCHECK` presente; (3)
  `ls /opt/mangateca` sin `src/` ni `pom.xml`; (4) `docker cp` del `application.jar` y `unzip -l` sin `db/seed` ni
  `*.pem` — **Modifica** `.github/workflows/ci.yml` — FR-009, FR-001, FR-003, US1-3, R13
- [X] T017 [US1] [DOC] `docs/deployment.md` (nuevo, enlazado desde `README.md`): comando de construcción; **cada**
  variable de `contracts/configuration.md` con su nombre exacto de entorno, si es obligatoria y su valor por defecto;
  mensajes de arranque estables; sondas (liveness = `HEALTHCHECK`, readiness sin Redis); apagado (plazo del
  orquestador mayor que `MANGATECA_SHUTDOWN_TIMEOUT`, 45 s con el defecto); UID `10001` y logs ECS por stdout;
  comando para generar las claves JWT locales — `docs/deployment.md`, **Modifica** `README.md` — FR-002, FR-004,
  FR-005, SC-001

**Checkpoint**: T010 en verde; quickstart §2 ejecutado a mano con el resultado esperado.

---

## Phase 4: User Story 2 - Ejecutar varias instancias sin cambiar el comportamiento (Priority: P1)

**Goal**: dos o más instancias contra la misma base y el mismo Redis, con caché coherente, cuota conjunta, cada tarea
programada en una sola instancia y degradación sin caída cuando Redis falla.

**Independent Test**: las ITs de dos contextos (T019–T025) y el entorno de dos instancias de quickstart §3.

### Tests for User Story 2

- [X] T018 [US2] [TEST] `TwoInstances`: arranca un segundo contexto de Spring (`SpringApplicationBuilder`, puerto
  aleatorio) contra la **misma** base de datos, el **mismo** índice de Redis y el **mismo** par de claves JWT que el
  contexto de la prueba (el perfil `test` genera claves efímeras por contexto: la prueba genera un par RSA en un
  directorio temporal y pasa `mangateca.identity.jwt.private-key-location` y `public-key-location` a los dos); permite activar caché (`spring.cache.type=caffeine`) y tareas programadas por propiedades;
  cierra el contexto al terminar. Reutiliza el patrón de `EventRepublicationIT` — `tapi/support/TwoInstances.java` —
  R9
- [X] T019 [P] [US2] [TEST] `MultiInstanceCatalogCacheIT`: con caché activa en A y B, ambas sirven (y guardan) el
  detalle de un producto y las calificaciones; un admin lo cambia por A; 1 000 lecturas alternadas A/B tras el
  commit devuelven el dato nuevo (0 viejas); un rollback no invalida — `tapi/catalog/MultiInstanceCatalogCacheIT.java`
  — US2-1, FR-010, FR-011, SC-003
- [X] T020 [P] [US2] [TEST] `MultiInstanceRateLimitIT`: con una cuota N pequeña por propiedad, N peticiones
  alternadas A/B se atienden y la N+1 (en cualquiera) recibe `429` con el mismo `ProblemDetail` y `Retry-After`
  (segundos enteros, ≥ 1) que hoy; repetido para `AUTH`, `GENERAL` y `PASSWORD_RECOVERY`; ninguna clave Redis contiene
  la dirección ni el nombre en claro — `tplatform/security/MultiInstanceRateLimitIT.java` — US2-2, FR-012, SC-004
- [X] T021 [P] [US2] [TEST] `MultiInstanceSessionIT`: login en A; el token de acceso se acepta en B; la renovación en
  B devuelve tokens válidos en A; el cierre de sesión en B revoca la renovación en A —
  `tapi/identity/MultiInstanceSessionIT.java` — US2-7, FR-019
- [X] T022 [P] [US2] [TEST] `SharedStoreDegradationIT` (contenedor Redis propio, pausado con
  `DockerClient.pauseContainerCmd` y reanudado): con Redis pausado, las lecturas públicas del catálogo y las
  calificaciones responden `200` con datos de la base; la cuota se cuenta por instancia (nunca `503`, también
  `AUTH`); readiness sigue `UP`; exactamente **una** WARN `Almacén compartido no disponible: se degrada a base de
  datos y límite por instancia` con `exception.type` y sin mensaje; `mangateca.shared_store.available` = 0,
  `transitions{state=down}` = 1, `failures{operation=…}` sube. Un cambio de catálogo durante la caída; al reanudar,
  una WARN `Almacén compartido recuperado`, `transitions{state=up}` = 1 y ninguna lectura devuelve el dato anterior
  — `tplatform/sharedstore/SharedStoreDegradationIT.java` — FR-013, FR-014, FR-021, SC-007, edges «almacén caído»
  y «almacén vuelve»
- [X] T023 [P] [US2] [TEST] `SchedulerLockIT` (A y B con los interruptores de las tareas activos; sin esperar a
  temporizadores, porque `OrderExpirationJob` usa `fixedDelayString = "PT30S"` y `EventPublicationCleanupJob`
  `cron = "0 15 3 * * *"` fijos en el código): la prueba invoca a la vez el método con proxy de cada tarea desde A y
  desde B y comprueba que solo una ejecuta el cuerpo; `mangateca.scheduler.skipped{task}` sube en la que
  no obtiene el bloqueo; un bloqueo tomado y no liberado (fila `shedlock` con `lock_until` futuro) impide ejecutar
  hasta que vence; los proxies se aplican a las tareas registradas con `@Bean` —
  `tplatform/scheduling/SchedulerLockIT.java` — US2-3, FR-015, FR-016, FR-021, SC-005
- [X] T024 [P] [US2] [TEST] `OrderExpirationMultiInstanceIT`: un pedido pendiente vencido con A y B ejecutando la
  expiración → se expira una vez, el stock reservado se libera una vez y se publica un solo evento de expiración —
  `tapi/order/OrderExpirationMultiInstanceIT.java` — US2-4, FR-020, SC-005
- [X] T025 [P] [US2] [TEST] `EventPublicationResubmissionIT`, que **sustituye** a `EventRepublicationIT` (borrarlo),
  con `mangateca.observability.events.scheduling.enabled=true` en A y B: una publicación `FAILED` con antigüedad ≥ 1 min la reenvía una sola instancia aunque A y B ejecuten la tarea a la
  vez, y el oyente la procesa una vez; una publicación con `completion_attempts` ≥ `max-attempts` no se reenvía; una
  `PROCESSING` reciente de otra instancia no se toca — `tplatform/observability/EventPublicationResubmissionIT.java`,
  borra `tplatform/observability/EventRepublicationIT.java` — US2-5, FR-018, FR-020

### Implementation for User Story 2

- [X] T026 [US2] [CODE] `SharedStoreAvailability`: estados `UP`/`DOWN`; un fallo de comando
  (`RedisConnectionFailureException`, `RedisSystemException`, `QueryTimeoutException`) pasa a `DOWN`; en `DOWN` las
  operaciones no tocan Redis hasta `retryAt` (último fallo + 5 s) y entonces **una** operación prueba; si funciona
  pasa a `UP` y ejecuta los ganchos de recuperación registrados; WARN por transición con los textos estables de
  `contracts/observability.md` (con `exception.type`, sin mensaje ni valores); gauge
  `mangateca.shared_store.available`, contadores `mangateca.shared_store.transitions{state=down|up}` y
  `mangateca.shared_store.failures{operation=cache_generation|cache_invalidation|rate_limit}` —
  `platform/sharedstore/SharedStoreAvailability.java` — FR-013, FR-021, R6
- [X] T027 [US2] [CODE] `SharedGenerations` (API pública de `platform`): regiones `catalog` y `ratings` con claves
  `mangateca:cache:generation:catalog` y `mangateca:cache:generation:ratings`; leer = `GET`, y si la clave falta un
  script Lua la crea de forma atómica con el valor de `redis.call('TIME')` en microsegundos; invalidar = `INCR`; con
  Redis no disponible, la lectura devuelve «sin generación» y la invalidación queda **pendiente**; al recuperar:
  ejecuta los ganchos (vaciar cachés locales) y después los `INCR` pendientes; el valor solo crece —
  `platform/SharedGenerations.java`, `res/redis/cache-generation.lua` — FR-010, FR-013, FR-014, data-model §2, §4
- [X] T028 [US2] [CODE] `CatalogCache` deja el `AtomicLong` y lee la generación de `SharedGenerations`; la
  invalidación sigue en `afterCommit` (un rollback no invalida); sin generación → carga de la base sin consultar ni
  llenar la caché; registra el gancho que vacía sus cachés Caffeine; claves `CacheKey(generation, request)`, carga
  única por clave, TTL y la regla de no guardar errores ni disponibilidad de stock sin cambios — **Modifica (025)**
  `api/catalog/application/CatalogCache.java` — FR-010, FR-011, FR-013, FR-014
- [X] T029 [P] [US2] [CODE] Lo mismo que T028 para la región `ratings`. Añadir `"platform"` a
  `allowedDependencies` del módulo `review` (hoy `{"catalog", "order", "identity"}`); sin esto `ModularityTests`
  falla al usar `SharedGenerations` (`catalog` no restringe dependencias) — **Modifica (025)**
  `api/review/application/RatingCache.java`, `api/review/package-info.java` — FR-010, FR-011, FR-013, FR-014,
  Constitución I
- [X] T030 [US2] [CODE] `SharedRateLimiter` (clase concreta, sin interfaz) y script Lua: clave
  `mangateca:ratelimit:{quota}:{sha256Hex(clientKey)}` (sorted set, `quota` en minúsculas); el script toma la hora con
  `redis.call('TIME')`, hace `ZREMRANGEBYSCORE` + `ZCARD`, y si cuenta < límite añade la petición (`ZADD` con miembro
  µs + sufijo aleatorio) y renueva `PEXPIRE` a la ventana; si no, devuelve el tiempo hasta que caduca el miembro más
  viejo; `Retry-After` = `ceil((score(miembro más viejo) + ventana − ahora) / 1 s)`, mínimo 1; con Redis no
  disponible delega en el `RateLimiter` en memoria actual para **todas** las cuotas y cuenta
  `failures{operation=rate_limit}`; solo cuenta peticiones atendidas — `platform/security/SharedRateLimiter.java`,
  `res/redis/rate-limit.lua` — FR-012, FR-013, data-model §3, R5
- [X] T031 [US2] [CODE] `RateLimitFilter` y `RateLimitedAuthenticationEntryPoint` llaman a `SharedRateLimiter` en
  vez de a `RateLimiter`; cuotas, ventanas, clave de cliente, cuerpo `429` y `Retry-After` sin cambios —
  **Modifica (020)** `platform/security/RateLimitFilter.java`, `platform/security/RateLimitedAuthenticationEntryPoint.java`
  — FR-012
- [X] T032 [US2] [CODE] `server.forward-headers-strategy: ${MANGATECA_FORWARD_HEADERS_STRATEGY:none}` y
  `server.tomcat.remoteip.internal-proxies: ${MANGATECA_TRUSTED_PROXIES:}`; el comportamiento por defecto no cambia
  (`TrustedProxyIT` y `UntrustedForwardedHeadersIT` en verde); actualizar el comentario existente — **Modifica**
  `res/application.yaml` — FR-012, R5
- [X] T033 [US2] [MIGRATION] `V21__scheduler_lock.sql` (ninguna migración aplicada se modifica): tabla `shedlock`
  con `name VARCHAR(64) PRIMARY KEY`, `lock_until TIMESTAMP NOT NULL`, `locked_at TIMESTAMP NOT NULL`,
  `locked_by VARCHAR(255) NOT NULL`; sin datos semilla; no es entidad JPA (`ddl-auto=validate` intacto) —
  `res/db/migration/V21__scheduler_lock.sql` — FR-015, data-model §1
- [X] T034 [US2] [CODE] Añadir `net.javacrumbs.shedlock:shedlock-spring` y `shedlock-provider-jdbc-template` 7.x
  (propiedad de versión común) — **Modifica** `pom.xml` — FR-015, R7
- [X] T035 [US2] [CODE] `SchedulerLockConfiguration` (`@EnableSchedulerLock(defaultLockAtMostFor = "PT10M")`, modo
  `PROXY_METHOD`, `JdbcTemplateLockProvider` con `usingDbTime()`) y `MeteredLockProvider`, decorador que cuenta
  `mangateca.scheduler.skipped{task=<nombre del bloqueo>}` cuando el bloqueo no se obtiene; `package-info.java` —
  `platform/scheduling/SchedulerLockConfiguration.java`, `platform/scheduling/MeteredLockProvider.java`,
  `platform/scheduling/package-info.java` — FR-015, FR-016, FR-021, edge «relojes desalineados»
- [X] T036 [US2] [CODE] `@SchedulerLock` en cada tarea, con estos valores exactos (clases y métodos no `final`):
  `order-expiration` `OrderExpirationJob.expireDue` PT5M / PT25S; `payment-idempotency-cleanup`
  `PaymentIdempotencyCleanupJob.purgeExpired` PT30M / PT5M; `refresh-token-cleanup` `RefreshTokenCleanupJob.run`
  PT30M / PT5M; `abandoned-cart-cleanup` `AbandonedCartCleanupJob.run` PT30M / PT5M; `event-publication-cleanup`
  `EventPublicationCleanupJob.run` PT30M / PT5M (`lockAtMostFor` / `lockAtLeastFor`). `EventPublicationMetrics.refresh`
  **sin** bloqueo — **Modifica** `api/order/config/OrderExpirationJob.java`,
  `api/order/config/PaymentIdempotencyCleanupJob.java`, `api/identity/config/RefreshTokenCleanupJob.java`,
  `api/cart/config/AbandonedCartCleanupJob.java`, `platform/observability/EventPublicationCleanupJob.java` — FR-015,
  FR-016, FR-017, US2-3, US2-4
- [X] T037 [US2] [CODE] Reenvío de eventos: `spring.modulith.events.republish-outstanding-events-on-restart: false`;
  monitor de antigüedad `published: PT5M`, `processing: PT10M`, `resubmitted: PT10M` (confirmar el nombre exacto de
  las propiedades de Modulith 2.1 con Context7); `mangateca.observability.events.resubmission.max-attempts:
  ${MANGATECA_EVENTS_RESUBMISSION_MAX_ATTEMPTS:5}` en `ObservabilityProperties`; `EventPublicationResubmissionJob`
  registrado bajo el mismo interruptor que las demás tareas de eventos
  (`@ConditionalOnBooleanProperty(name = "mangateca.observability.events.scheduling.enabled", matchIfMissing = true)`,
  apagado en el perfil `test`), cada 5 min con `@SchedulerLock(name = "event-publication-resubmission", lockAtMostFor = "PT10M", lockAtLeastFor =
  "PT4M")` que llama a `FailedEventPublications.resubmit(ResubmissionOptions.defaults().withMinAge(PT1M)
  .withFilter(p -> p.getCompletionAttempts() < maxAttempts))` — **Modifica** `res/application.yaml`,
  `platform/observability/ObservabilityProperties.java`; nuevo
  `platform/observability/EventPublicationResubmissionJob.java` — FR-018, FR-020, R8
- [X] T038 [P] [US2] [INFRA] Entorno local de dos instancias: `app-1` y `app-2` (`build: ..`, `stop_grace_period:
  45s`, `MANGATECA_FORWARD_HEADERS_STRATEGY=native`, `MANGATECA_TRUSTED_PROXIES` con la red interna, sin
  `webhook-url` apuntando al balanceador), `balancer` (`nginx:1.29-alpine`, turno rotatorio,
  `proxy_set_header X-Forwarded-For`, publica `127.0.0.1:8080`), `postgres:18`, `redis:8` con `--requirepass`,
  `mailpit`, Prometheus (rastrea `app-1` y `app-2` por separado) y Grafana; variables sin secretos reales en el
  ejemplo; los secretos llegan por `deploy/.env` (no versionado) — `deploy/compose.production.yaml`,
  `deploy/nginx.conf`, `deploy/prometheus.yml`, `deploy/production.env.example`, **Modifica** `.gitignore` —
  FR-008, FR-021, R10, R12
- [X] T039 [US2] [DOC] Sección «Varias instancias» en `docs/deployment.md`: entorno de dos instancias y comandos de
  quickstart §3, cabeceras de proxy (aviso: confiar en cualquier origen permite falsificar `X-Forwarded-For`), mismas
  claves JWT en todas las instancias, límite de la pasarela simulada (pagos y notificaciones en la instancia que
  cobró, R10) — **Modifica** `docs/deployment.md` — FR-008, FR-019

**Checkpoint**: T018–T025 en verde; `./mvnw -B verify` en verde; quickstart §3 ejecutado a mano.

---

## Phase 5: User Story 3 - Seguir una petición de principio a fin (Priority: P2)

**Goal**: cada petición, oyente y tarea programada deja una traza OTLP con sus pasos, sin datos sensibles, enlazada
con los logs y con los exemplars de las métricas.

**Independent Test**: las ITs T041–T046 con `InMemorySpanExporter`, y quickstart §4 (pedido completo → traza en
Grafana Tempo desde el `traceId` del log).

### Tests for User Story 3

- [X] T040 [US3] [CODE] Añadir `spring-boot-starter-opentelemetry`,
  `net.ttddyy.observation:datasource-micrometer-spring-boot` 2.2.x y, con `scope test`,
  `io.opentelemetry:opentelemetry-sdk-testing` (versión del BOM de Boot) — **Modifica** `pom.xml` — FR-022, FR-031,
  R11
- [X] T041 [US3] [TEST] `TracingTestSupport`: configuración de prueba con un bean `InMemorySpanExporter` y helpers
  para buscar trazas por nombre de paso y atributo — `tplatform/observability/TracingTestSupport.java` — R11
- [X] T042 [P] [US3] [TEST] `TraceStructureIT`: un checkout con pago simulado produce una traza con paso raíz
  `<METHOD> <plantilla>` (método, `uri` plantilla, `status`, `outcome`), hijos JDBC `query`,
  `mangateca.payment.gateway{operation}`, comandos Redis y, en la **misma** traza, el oyente asíncrono con
  `mangateca.mail.send{type}`; una tarea programada produce su propia traza raíz `tasks.scheduled.execution` con sus
  consultas; una petición con `traceparent` entrante continúa ese `traceId`; el recurso lleva
  `service.name=mangateca-api` y `service.instance.id` — `tplatform/observability/TraceStructureIT.java` — US3-1,
  US3-2, US3-5, US3-7, FR-022, FR-023, FR-024, FR-029
- [X] T043 [P] [US3] [TEST] `TraceErrorIT`: un `500` gestionado por `GlobalExceptionHandler` (usar `ProbeController`
  existente) marca el paso raíz como `ERROR` con `exception.type` = nombre completo de la clase, sin mensaje, sin
  evento con traza de pila — `tplatform/observability/TraceErrorIT.java` — US3-4, FR-027
- [X] T044 [P] [US3] [TEST] `TraceDataHygieneIT`: flujo completo de registro, login, checkout y pago; ningún atributo
  ni evento de ningún paso contiene valores de parámetros (`jdbc.params[*]`), `http.url`, cadena de consulta,
  cuerpos, `Authorization`, cookies, tokens, contraseñas ni correos (buscar los valores concretos usados en la
  prueba); los pasos Redis no llevan argumentos — `tplatform/observability/TraceDataHygieneIT.java` — FR-026,
  SC-010, edge «trazas con datos sensibles»
- [X] T045 [P] [US3] [TEST] `TraceLogCorrelationIT`: cada línea de log ECS de una petición lleva `requestId` (sin
  cambios) y los campos de traza y de paso, y el de traza coincide con el `traceId` exportado; fija el nombre exacto
  de los campos ECS — `tplatform/observability/TraceLogCorrelationIT.java` — US3-3, FR-025
- [X] T046 [P] [US3] [TEST] `TracingExporterUnavailableIT`: con `OTEL_EXPORTER_OTLP_ENDPOINT` apuntando a un puerto
  cerrado, las peticiones responden igual y sin errores hacia el cliente; sin endpoint configurado no se crea
  exportador y los logs siguen llevando el `traceId`; no se exportan métricas ni logs por OTLP —
  `tplatform/observability/TracingExporterUnavailableIT.java` — US3-6, FR-031
- [X] T047 [P] [US3] [TEST] `TracingExclusionIT`: peticiones a `/actuator/health`, `/actuator/prometheus`,
  `/v3/api-docs` y `/swagger-ui/index.html` no producen pasos; no hay pasos de filtros de Spring Security; con
  muestreo 0 una petición que publica un evento no exporta ni la raíz ni el oyente (decisión de traza completa) —
  `tplatform/observability/TracingExclusionIT.java` — FR-028, FR-030, edge «muestreo»

### Implementation for User Story 3

- [X] T048 [US3] [CODE] Configuración de trazas: `management.tracing.sampling.probability:
  ${MANGATECA_TRACING_SAMPLING_PROBABILITY:0.1}`; exportación OTLP/HTTP de trazas desde
  `${OTEL_EXPORTER_OTLP_ENDPOINT}` (`/v1/traces`); `management.otlp.metrics.export.enabled: false` y sin exportación
  de logs; datasource-micrometer con `jdbc.includes: QUERY` y sin valores de parámetros;
  `management.observations.enable.spring.security: false`; atributos de recurso `service.name=mangateca-api` y
  `service.instance.id=${HOSTNAME:local}`; muestreo `1.0` en `dev` y `test` — **Modifica** `res/application.yaml`,
  `res/application-dev.yaml`, `src/test/resources/application-test.yaml` — FR-025, FR-026, FR-028, FR-031
- [X] T049 [US3] [CODE] `TracingConfiguration` con: `ServerRequestObservationConvention` propia que elimina
  `http.url` (queda método, plantilla, estado, resultado); `ObservationPredicate` que deniega las observaciones de
  servidor de `/actuator/**`, `/v3/api-docs/**` y `/swagger-ui/**`; registro de `RedactingTracingObservationHandler`
  (subclase de `DefaultTracingObservationHandler`) que registra en el paso un error sintético con solo el nombre de la
  clase, sin mensaje ni pila, y el atributo `exception.type`; si Boot 4.1 no autoconfigura la observación de Lettuce
  (lo detecta T042), registrar `MicrometerTracing` sobre el `ObservationRegistry` con un
  `LettuceClientConfigurationBuilderCustomizer`, sin argumentos de comandos —
  `platform/observability/TracingConfiguration.java`,
  `platform/observability/RedactingTracingObservationHandler.java` — FR-022, FR-023, FR-026, FR-027, FR-030
- [X] T050 [US3] [CODE] Componer `CorrelationTaskDecorator` con `ContextPropagatingTaskDecorator` (`CompositeTaskDecorator`
  de Spring Framework 7; si no existe, composición a mano) para que los oyentes asíncronos continúen la traza y
  mantengan `requestId` — **Modifica (016)** `platform/observability/ObservabilityConfiguration.java` — FR-024,
  FR-025, FR-028
- [X] T051 [US3] [CODE] En el manejo de errores no controlados (`500`), marcar la observación de servidor con
  `ServerHttpObservationFilter.findObservationContext(request).ifPresent(c -> c.setError(ex))`; respuestas sin
  cambios — **Modifica** `platform/web/GlobalExceptionHandler.java` — FR-027, US3-4
- [X] T052 [P] [US3] [CODE] Observación `mangateca.mail.send` con la etiqueta `type` (enum del tipo de correo) alrededor
  del envío, sin destinatario, asunto ni cuerpo; `mangateca.mail.sent` y `mangateca.mail.failures` sin cambios —
  **Modifica** `api/mail/EmailSender.java` — FR-023
- [X] T053 [P] [US3] [CODE] Observación `mangateca.payment.gateway` con `operation` = `charge` | `find` | `refund` en
  cobro, consulta y reembolso, sin token, importes ni referencias — **Modifica (028)**
  `api/order/payment/SimulatedPaymentGateway.java` — FR-023
- [X] T054 [US3] [INFRA] Stack local de trazas: servicio Tempo (OTLP en 4318) en el perfil `observability` de
  `compose.yaml` y en `deploy/compose.production.yaml` (con `OTEL_EXPORTER_OTLP_ENDPOINT` en `app-1`/`app-2`);
  `observability/tempo/tempo.yaml`; Prometheus con `--enable-feature=exemplar-storage` (y en `deploy/prometheus.yml`);
  fuente de datos Tempo en Grafana con enlace exemplar → traza — **Modifica** `compose.yaml`,
  `deploy/compose.production.yaml`, `observability/prometheus/prometheus.yml`, `deploy/prometheus.yml`,
  `observability/grafana/provisioning/datasources/`; nuevo `observability/tempo/tempo.yaml` — FR-032, SC-009
- [X] T055 [US3] [DOC] Copiar a `contracts/observability.md` los nombres exactos de los campos ECS de traza y de paso
  fijados por T045 — **Modifica** `specs/032-production-scaling-tracing/contracts/observability.md` — FR-025

**Checkpoint**: T041–T047 en verde; `./mvnw -B verify` en verde; quickstart §4 ejecutado a mano (< 2 min de log a
traza).

---

## Phase 6: Polish & Cross-Cutting (documentación, semilla, rendimiento, validación)

- [X] T056 [P] [DOC] ADR-009: retirar «Límite conocido» de una sola instancia, describir generación compartida +
  entradas locales y apuntar a ADR-016; ADR-004: Redis en `compose.yaml` y Tempo en el perfil `observability` —
  **Modifica** `docs/adr/ADR-009-catalog-cache.md`, `docs/adr/ADR-004-docker-compose-dev.md` — FR-033
- [X] T057 [P] [DOC] `docs/security.md`: cuota conjunta en Redis con claves hasheadas, degradación por instancia
  (también `AUTH`, nunca `503`), cabeceras de proxy de confianza, contraseña de Redis y cifrado activable; ya no
  describe el conteo por instancia como límite — **Modifica** `docs/security.md` — FR-012b, FR-013, FR-033
- [X] T058 [P] [DOC] `docs/observability.md`: trazas (pasos, atributos prohibidos, muestreo, exclusiones y pérdida
  de `http.server.requests` en `/actuator/**`), campos de log nuevos, métricas nuevas, `max()` y no `sum()` para
  `mangateca.events.pending*`, reenvío periódico con tope de intentos (antes: en cada reinicio), cómo ir de una línea
  de log o de un pico de métrica a la traza; retirar la republicación al arrancar como límite de una instancia —
  **Modifica** `docs/observability.md` — FR-032, FR-033, SC-009
- [X] T059 [P] [DOC] Nota en el catálogo de semilla: la semilla no viaja en la imagen (perfil `container-image`); sin
  escenarios nuevos (la feature no añade entidades, estados ni motivos) — **Modifica** `docs/seed-data.md` —
  CLAUDE.md (datos semilla), FR-001
- [X] T060 [TEST] Verificación completa antes del commit: `./mvnw -B verify` en verde, incluidos `SeedDataIT` (carga
  la semilla completa con Redis y ShedLock en el contexto), `ModularityTests` (`ApplicationModules.verify()` sin
  excepciones nuevas) y `SchemaDriftIT` con V21. Comparar el tiempo total de la suite con el de `main` (trazas al
  100 % y spans JDBC en el perfil `test`); si empeora más de un 10 %, bajar el muestreo del perfil `test` y activarlo
  solo en las ITs de trazas — sin archivos — CLAUDE.md, Constitución VI
- [X] T061 [DOC] Rendimiento con la prueba de referencia de 025 (`load-test/run.sh`): (1) una instancia desde la
  imagen con muestreo `0.1` → p95 de lecturas del catálogo ≤ referencia × 1,10; (2) misma carga total por el
  balanceador con dos instancias → p95 ≤ resultado de (1) × 1,10; (3) como (1) pero con
  `OTEL_EXPORTER_OTLP_ENDPOINT` apuntando a un recolector detenido → p95 ≤ resultado de (1) × 1,10 y 0 errores;
  anotar resultados — **Modifica** `docs/performance.md` — SC-008, SC-008a, FR-031, US3-6
- [X] T062 [DOC] Ejecutar quickstart §2–§4 completo (incl. apagado bajo carga, `kill` de una instancia y
  `pause`/`unpause` de Redis) y anotar el resultado de cada fila en el registro de verificación de la feature —
  `specs/032-production-scaling-tracing/quickstart.md` — SC-001, SC-002, SC-005, SC-006, SC-007, SC-009

---

## Dependencies & Execution Order

- **Phase 1**: T001–T003 sin dependencias (antes de añadir dependencias, Constitución III). T004 → T005, T006.
- **Phase 2** depende de T004–T006. T007 (RED) → T008 → T009. **Bloquea US1, US2 y US3.**
- **US1 (Phase 3)** depende de Phase 2. T010 (RED) → T011, T012 → T013, T014 → T015 → T016; T017 tras T015.
- **US2 (Phase 4)** depende de Phase 2; no depende de US1 salvo T038 (usa el `Dockerfile` de T015).
  T018 → T019–T025 (RED) → T026 → T027 → T028, T029; T026 → T030 → T031; T032; T033 → T034 → T035 → T036, T037;
  T038 tras T015; T039 tras T038 y T017.
- **US3 (Phase 5)** depende de Phase 2; T054 depende de T038 (`deploy/`). T040 → T041 → T042–T047 (RED) → T048 →
  T049, T050, T051, T052, T053 → T054 → T055 (tras T045).
- **Phase 6** depende de US1–US3. T056–T059 en paralelo; T060 tras todo el código; T061 y T062 al final.

```text
Setup ─▶ Foundational ─▶ US1 ─┬─▶ US2 ─┬─▶ Polish
                              └────────┴─▶ US3 ─▶ Polish
```

US2 y US3 tocan archivos compartidos (`pom.xml`, `application.yaml`, `deploy/compose.production.yaml`), así que se
implementan en secuencia; cada una se prueba de forma independiente con sus ITs.

## Parallel Opportunities

- Setup: T001, T002, T003.
- US1: T013 y T014.
- US2: los tests T019–T025 tras T018; T029 en paralelo con T028; T038 en paralelo con T026–T037.
- US3: los tests T042–T047 tras T041; T052 y T053.
- Polish: T056–T059.

```text
# US2, tests RED en paralelo (tras T018 TwoInstances)
T019 MultiInstanceCatalogCacheIT | T020 MultiInstanceRateLimitIT | T021 MultiInstanceSessionIT
T022 SharedStoreDegradationIT    | T023 SchedulerLockIT          | T024 OrderExpirationMultiInstanceIT
T025 EventPublicationResubmissionIT
# US3, tests RED en paralelo (tras T041 TracingTestSupport)
T042 TraceStructureIT | T043 TraceErrorIT | T044 TraceDataHygieneIT
T045 TraceLogCorrelationIT | T046 TracingExporterUnavailableIT | T047 TracingExclusionIT
```

## Implementation Strategy

- **MVP**: Phase 1 + Phase 2 + US1. Entrega una imagen reproducible y verificada en CI, que ya puede desplegarse como
  instancia única con Redis.
- Después US2 (elimina los límites de una sola instancia) y US3 (trazas); por último Phase 6.
- **Commits sugeridos** (agrupados por fase, Conventional Commits con IDs de tarea):
  1. `feat(platform): package the api as a container image with a required shared store (T001-T017)`.
  2. `feat(platform): coordinate cache, rate limits and scheduled jobs across instances (T018-T039)`.
  3. `feat(platform): add distributed tracing with OpenTelemetry (T040-T055)`.
  4. `docs(platform): multi-instance docs, seed note, and performance results (T056-T062)`.

## Trazabilidad escenarios → tests

| Escenarios | Test |
|-----------|------|
| FR-012a, FR-012b, edge «imagen sin almacén» | T007 `SharedStoreStartupIT` |
| US1-2, US1-6, FR-002, FR-006 | T010 `ImageConfigurationContractIT` |
| US1-1, US1-3, US1-5, FR-001, FR-003, FR-004, FR-009 | T016 humo de CI |
| US1-4, FR-005, SC-001, SC-002 | T062 (quickstart §2–§3, manual) |
| US2-1, FR-010, FR-011, SC-003 | T019 `MultiInstanceCatalogCacheIT` |
| US2-2, FR-012, SC-004 | T020 `MultiInstanceRateLimitIT`; `RateLimitIT`, `TrustedProxyIT` existentes |
| US2-3, FR-015, FR-016, FR-021, SC-005 | T023 `SchedulerLockIT` |
| US2-4, FR-020 | T024 `OrderExpirationMultiInstanceIT` |
| US2-5, FR-018 | T025 `EventPublicationResubmissionIT` |
| US2-6, SC-006 | T062 (quickstart §3, manual) |
| US2-7, FR-019 | T021 `MultiInstanceSessionIT` |
| FR-013, FR-014, SC-007, edges «almacén caído / vuelve» | T022 `SharedStoreDegradationIT` |
| FR-017 | sin bloqueo (T036); documentación `max()` (T058) |
| US3-1, US3-2, US3-5, US3-7, FR-022…FR-024, FR-029 | T042 `TraceStructureIT` |
| US3-3, FR-025 | T045 `TraceLogCorrelationIT` |
| US3-4, FR-027 | T043 `TraceErrorIT` |
| FR-026, SC-010 | T044 `TraceDataHygieneIT` |
| US3-6, FR-031 | T046 `TracingExporterUnavailableIT` (errores); T061 paso 3 (latencia) |
| FR-028, FR-030, edge «muestreo» | T047 `TracingExclusionIT` |
| FR-032, SC-009 | T062 (quickstart §4, manual) |
| SC-008, SC-008a | T061 (medición manual registrada) |
| FR-033 | T001–T003, T056–T058 |
| Semilla (CLAUDE.md) | T060 `SeedDataIT` |


---

## Phase 7: Convergence

- [X] T063 Add HTTP 5xx observation error tagging (`ServerHttpObservationFilter.findObservationContext(...).ifPresent(c -> c.setError(ex))`) to `handleExceptionInternal` when `statusCode.is5xxServerError()` in `GlobalExceptionHandler.java` per FR-027 / plan: advice global (partial)
- [X] T064 Switch `SimulatedNotificationDeliverer.deliver` in `SimulatedNotificationDeliverer.java` to pass a parameterized URI template (without exposing raw query string in trace attributes) and assert the outbound webhook client span in `TraceStructureIT` / `TraceDataHygieneIT` per FR-023, FR-026 (partial)
- [X] T065 Update `docs/deployment.md` (and check `deploy/production.env.example` / `deploy/compose.production.yaml` notes) to include `tempo` in the multi-instance stack description, align the `/actuator/info` fields description with `pom.xml`, and list the missing configurable environment variables (`MANGATECA_SHIPPING_FLAT_RATE`, `MANGATECA_SHIPPING_FREE_THRESHOLD`, `SPRING_MAIL_PORT`, `MANGATECA_RATE_LIMIT_*`, `MANGATECA_CACHE_TIME_TO_LIVE`) per FR-002, FR-006, FR-008 (partial)
- [X] T066 Configure upstream `keepalive` in `deploy/nginx.conf` and re-evaluate `SC-008a` under `load-test/run.sh` (aligning or recording `2m` vs `025` `10m` reference parameters cleanly in `docs/performance.md` and `specs/032-production-scaling-tracing/quickstart.md`) per SC-008a, T061 (contradicts)
- [X] T067 Extend `ImageConfigurationContractIT` to bind and assert the 6 optional feature-032 environment variables (`MANGATECA_FORWARD_HEADERS_STRATEGY`, `MANGATECA_TRUSTED_PROXIES`, `OTEL_EXPORTER_OTLP_ENDPOINT`, `MANGATECA_TRACING_SAMPLING_PROBABILITY`, `MANGATECA_EVENTS_RESUBMISSION_MAX_ATTEMPTS`, `HOSTNAME`) and `info.has("process") == false` per `plan: configuration contract` / FR-002, FR-006 (partial)
- [X] T068 Assert per-operation `mangateca.shared_store.failures` tags (`cache_generation`, `cache_invalidation`, `rate_limit`) in `SharedStoreDegradationIT`, assert scheduled root span name `tasks.scheduled.execution` in `TraceStructureIT`, and remove the obsolete `platform`-dependency comment in `RatingCache.java` per FR-021, FR-024, T022, T042 (partial)

## Phase 8: Convergence

- [X] T069 Wrap `mangateca_events_pending` and `mangateca_events_pending_oldest_age_seconds` with `max(...)` in `observability/grafana/dashboards/mangateca.json` per `contracts/observability.md` / FR-017, FR-032 (partial)
- [X] T070 Add the 7 optional environment variables (`SPRING_MAIL_PORT`, `MANGATECA_SHIPPING_FLAT_RATE`, `MANGATECA_SHIPPING_FREE_THRESHOLD`, `MANGATECA_CACHE_TIME_TO_LIVE`, `MANGATECA_RATE_LIMIT_AUTH_REQUESTS_PER_MINUTE`, `MANGATECA_RATE_LIMIT_GENERAL_REQUESTS_PER_MINUTE`, `MANGATECA_RATE_LIMIT_PASSWORD_RECOVERY_REQUESTS_PER_HOUR`) to `specs/032-production-scaling-tracing/contracts/configuration.md` and `ImageConfigurationContractIT`, and document the `password_recovery` quota in `docs/security.md` per `contracts/configuration.md` / FR-002 (partial)
- [X] T071 Align `deploy/compose.production.yaml` (`nginx:1.29-alpine` and optional `grafana` service) with `specs/032-production-scaling-tracing/plan.md` / `T038`, or align `specs/032-production-scaling-tracing/plan.md` if `grafana` remains in `compose.yaml` (`observability` profile) per `plan: Source Code` / T038 (contradicts)
