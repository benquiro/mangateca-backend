# Implementation Plan: Production Packaging, Horizontal Scaling and Distributed Tracing

**Branch**: `032-production-scaling-tracing` | **Date**: 2026-11-14 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/032-production-scaling-tracing/spec.md`

**Constitución de referencia**: v8.0.0 (sin enmiendas).

## Summary

La aplicación pasa a ser una imagen de contenedor (US1). Esa imagen puede ejecutarse en varias instancias
contra la misma base de datos sin cambiar lo que ven los clientes (US2), y cada petición deja una traza con
sus pasos y tiempos (US3).

Decisiones clave (detalle en [research.md](research.md)):

1. **Imagen** (R1–R3):
   - `Dockerfile` multi-etapa sobre Temurin 25, con usuario `10001`.
   - Sonda de liveness con `bash`; la base no trae `curl`, verificado.
   - Perfil Maven `container-image` que excluye `db/seed/**` del jar.
   - Apagado ordenado con plazo configurable y sin perfil `prod`.
2. **Caché** (R4): generación compartida en Redis (`GET`/`INCR`) y entradas locales en Caffeine.
   - Sin serializar vistas.
   - Con Redis caído se lee de la base de datos.
   - Al recuperarlo, cada instancia vacía su caché local y repite las invalidaciones pendientes.
3. **Límite de peticiones** (R5): ventana deslizante exacta en Redis con un script Lua atómico.
   - Respaldo por instancia con el `RateLimiter` actual.
   - Cabeceras de proxy de confianza opcionales para la clave de cliente detrás del balanceador.
4. **Degradación** (R6): `SharedStoreAvailability` con estados UP/DOWN.
   - Reintento cada 5 s, una WARN y una métrica por transición.
   - Lettuce rechaza los comandos al momento sin conexión; Redis fuera de la salud.
5. **Tareas** (R7): ShedLock 7.x con JDBC y hora de la base de datos.
   - Tabla `shedlock` (`V21`).
   - Plazos `lockAtMostFor`/`lockAtLeastFor` por tarea.
   - Contador de ejecuciones omitidas.
6. **Eventos** (R8): adiós a la republicación al arrancar.
   - Monitor de antigüedad de Modulith 2.
   - Reenvío periódico de las `FAILED` bajo bloqueo, con tope de intentos.
7. **Trazas** (R11): `spring-boot-starter-opentelemetry` y datasource-micrometer.
   - Observaciones propias para correo y pasarela.
   - Propagación de contexto a los oyentes asíncronos.
   - Limpieza de excepciones y de `http.url`.
   - Exclusión de `/actuator/**` y de la documentación.
   - Tempo en Grafana.
8. **Entorno de dos instancias** (R12): `deploy/compose.production.yaml` con nginx. **CI** (R13): job que
   construye la imagen y la prueba con un humo.

## Technical Context

**Language/Version**: Java 25 (LTS), `--release 25`

**Primary Dependencies**: Spring Boot 4.1.2 (MVC, Data JPA, Security, Actuator), Spring Modulith 2.1.2,
springdoc-openapi.

**Dependencias nuevas** (ADR-016, ADR-017):
- `spring-boot-starter-data-redis` (Lettuce);
- `net.javacrumbs.shedlock:shedlock-spring` y `shedlock-provider-jdbc-template` 7.x;
- `spring-boot-starter-opentelemetry`;
- `net.ttddyy.observation:datasource-micrometer-spring-boot` 2.2.x;
- solo para pruebas, `io.opentelemetry:opentelemetry-sdk-testing`, con la versión del BOM de Boot.

**Storage**:
- **PostgreSQL 18**: migración `V21__scheduler_lock.sql` (tabla `shedlock`).
- **Redis 8**: generaciones de caché y contadores de cuota; ver [data-model.md](data-model.md).

**Testing**:
- JUnit 5, Testcontainers PostgreSQL y Redis (con contraseña e índice de base de datos por contexto),
  `@WebMvcTest`.
- ITs con dos contextos de Spring para US2 e `InMemorySpanExporter` para US3.
- Humo de la imagen en CI; Gatling bajo demanda para SC-008 y SC-008a.

**Target Platform**: contenedor Linux (Ubuntu 26.04, Temurin 25 JRE) detrás de un balanceador.

**Project Type**: web-service (monolito modular).

**Performance Goals**:
- **SC-008**: p95 de lecturas del catálogo ≤ 110 % de la referencia de 025 con una instancia y muestreo de
  0.1.
- **SC-008a**: la misma carga sobre dos instancias, p95 ≤ 110 % del resultado de una instancia.
- **SC-001**: `UP` en menos de 60 s.

**Constraints**:
- Comportamiento observable idéntico con 1 o N instancias (FR-020).
- Redis caído no tumba la readiness ni responde `503`.
- Trazas sin datos sensibles (SC-010).
- Ningún cambio de contrato HTTP.

**Scale/Scope**: módulos `platform` (almacén compartido, cuota, bloqueos, trazas), `catalog` y `review`
(origen de la generación), `order`, `identity`, `cart` y `mail` (anotaciones de bloqueo y observaciones);
`Dockerfile`, compose, CI y documentación.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principio | Evaluación | Estado |
|-----------|-----------|--------|
| I. Monolito modular | Sigue siendo **un** artefacto desplegable; varias réplicas del mismo monolito no son microservicios. El código nuevo transversal vive en `platform`, y `SharedGenerations` va en su paquete raíz (API pública), que usan `catalog` y `review`. Las observaciones de correo y pasarela quedan dentro de sus módulos. `review` restringe sus dependencias (`catalog`, `order`, `identity`), así que se añade `platform` a su `allowedDependencies` para usar `SharedGenerations`; `catalog` no restringe. `ApplicationModules.verify()` sin excepciones nuevas | ✅ |
| II. Integridad del dominio | Sin invariantes de negocio nuevas. La expiración de pedidos conserva su `FOR UPDATE`, que garantiza la única liberación de stock aunque el bloqueo venza | ✅ |
| III. Stack y dependencias | Cinco dependencias nuevas, todas Apache-2.0 y compatibles con Boot 4/Java 25, justificadas en ADR-015/016/017 con descarte de lo nativo. Sin APIs deprecadas: ShedLock en modo `PROXY_METHOD`, no el deprecado `PROXY_SCHEDULER`. No se quita ninguna dependencia base | ✅ |
| IV. Persistencia | `V21` nueva, sin tocar las aplicadas; `ddl-auto=validate` intacto (la tabla `shedlock` no es entidad JPA). Sin N+1 ni listados nuevos | ✅ |
| IV. Contrato HTTP | Sin rutas ni DTOs nuevos; `429` y `ProblemDetail` sin cambios | ✅ |
| V. Seguridad | Sin mecanismos de autenticación nuevos. Contraseña de Redis obligatoria fuera de `dev` y nunca registrada; cifrado activable. Claves de cuota hasheadas. Cabeceras de proxy desactivadas por defecto y solo de orígenes de confianza (`internal-proxies`). Trazas sin tokens, cuerpos ni PII (SC-010) | ✅ |
| VI. Calidad | Tests obligatorios intactos. Se añaden ITs de lo vital: coherencia de caché y cuota entre instancias, única ejecución de tareas, degradación, higiene de trazas. Sin tests de getters ni configuración trivial | ✅ |
| VII. KISS/YAGNI | Ver trade-offs abajo | ✅ |
| Higiene operacional | Secretos solo por entorno. Actuator sigue exponiendo `health` (con sus grupos), `info` y `prometheus`; `info` solo versión y commit. Métricas nuevas con dimensiones finitas sin PII. Logs ECS por stdout | ✅ |
| Datos semilla (CLAUDE.md) | Sin escenarios nuevos (no hay entidades, estados ni motivos de negocio). `SeedDataIT` debe pasar con Redis y ShedLock; la imagen excluye `db/seed/**` | ✅ |

### Trade-offs (VII)

**`SharedGenerations` (generación compartida) y no `RedisCacheManager`**
1. **Problema**: la generación vive en un `AtomicLong` por JVM, así que un cambio en una instancia no
   invalida las demás.
2. **Alternativa descartada**: guardar también los valores en Redis. Exige serializar vistas genéricas y
   claves con `Sort`, versionar el formato para el despliegue escalonado y pagar red más deserialización
   en cada acierto, todo para mejorar la tasa de aciertos, que la spec no pide.
3. **Costo**: un componente en `platform` y un `GET` por lectura. `CatalogCache` y `RatingCache` cambian la
   fuente de su generación y no su forma.

**`SharedRateLimiter` que compone el `RateLimiter` actual**
1. **Problema**: la cuota se cuenta en memoria, así que con N instancias el límite efectivo es N veces el
   configurado. Además hace falta un respaldo exacto por instancia cuando Redis cae.
2. **Alternativa descartada**: una interfaz `RateLimiter` con dos implementaciones (sería especulativa:
   solo hay un llamador) o reescribir el respaldo dentro del nuevo.
3. **Costo**: una clase concreta y un script Lua. El respaldo es el código ya probado de 020.

**`SharedStoreAvailability` (estado UP/DOWN con reintento)**
1. **Problema**: sin él, cada petición pagaría el timeout de Redis caído y habría una WARN por petición, no
   una por transición (FR-013).
2. **Alternativa descartada**: Resilience4j, una dependencia para dos estados. Tampoco sirve capturar la
   excepción en cada uso, porque no da transiciones únicas ni la recuperación de R4.
3. **Costo**: una clase pequeña que alimentan los tres usos de Redis.

**`MeteredLockProvider` (decorador del `LockProvider`)**
1. **Problema**: FR-021 pide contar las ejecuciones omitidas por bloqueo, y ShedLock no expone esa métrica.
2. **Alternativa descartada**: usar `LockingTaskExecutor` en cada tarea, que cambia las 6 tareas y quita las
   anotaciones declarativas.
3. **Costo**: un decorador de un método.

**`RedactingTracingObservationHandler` y la convención de servidor sin `http.url`**
1. **Problema**: el puente de OpenTelemetry registra el mensaje y la pila de la excepción (FR-027), y la
   convención por defecto añade la ruta concreta (FR-026).
2. **Alternativa descartada**: un `SpanExporter` decorador, que exportaría dos veces junto al de Boot, o un
   `ObservationFilter`, que llega tarde porque `onError` ya se ejecutó.
3. **Costo**: una subclase del manejador de Micrometer y una convención, ambas en `platform.observability`.

**Observaciones manuales de correo y pasarela**
1. **Problema**: FR-023 exige esos pasos, y `JavaMailSender` y la pasarela en proceso no tienen observación
   nativa.
2. **Alternativa descartada**: `@Observed` con AOP, que pide `spring-boot-starter-aspectj` (dependencia nueva)
   para dos sitios.
3. **Costo**: un `Observation.observe(...)` en cada punto.

**Reenvío periódico de eventos con tope de intentos**
1. **Problema**: republicar al arrancar procesa dos veces con varias instancias, y la documentación de
   Modulith lo desaconseja.
2. **Alternativa descartada**: reenviar solo al arrancar. Una publicación huérfana esperaría al siguiente
   reinicio, peor que hoy.
3. **Costo**: una tarea con bloqueo y una propiedad (`max-attempts`). Antes una publicación fallida se
   reintentaba en cada reinicio; ahora hasta 5 veces, cada 5 min. Queda documentado.

Re-evaluación tras el diseño (Phase 1): sin violaciones; *Complexity Tracking* vacío.

## Project Structure

### Documentation (this feature)

```text
specs/032-production-scaling-tracing/
├── plan.md              # Este archivo
├── research.md          # Phase 0
├── data-model.md        # Phase 1
├── quickstart.md        # Phase 1
├── contracts/
│   ├── configuration.md # Variables, sondas, apagado, mensajes de arranque
│   └── observability.md # Pasos, atributos prohibidos, campos de log, métricas nuevas
├── checklists/
└── tasks.md             # Phase 2 (/speckit-tasks)
```

### Source Code (repository root)

```text
Dockerfile                                   # nuevo: multi-etapa, usuario 10001, HEALTHCHECK
.dockerignore                                # nuevo
docker/healthcheck.sh                        # nuevo: GET /actuator/health/liveness con bash /dev/tcp
deploy/
├── compose.production.yaml                  # nuevo (8 servicios): app-1, app-2, nginx (nginx:1.27-alpine), postgres, redis, mailpit, tempo, prometheus (Grafana usa compose.yaml --profile observability)
├── nginx.conf                               # nuevo: turno rotatorio, X-Forwarded-For
├── prometheus.yml                           # nuevo: rastrea app-1 y app-2 por separado
└── production.env.example                   # nuevo: variables sin secretos reales
compose.yaml                                 # + redis (dev), + tempo (perfil observability), exemplars en prometheus
observability/
├── tempo/tempo.yaml                         # nuevo
├── prometheus/prometheus.yml                # exemplars (OpenMetrics)
└── grafana/provisioning/datasources/        # + Tempo, enlace exemplar → traza
pom.xml                                      # dependencias nuevas, perfil container-image
.github/workflows/ci.yml                     # + job image (build + humo)

src/main/resources/
├── application.yaml                         # redis, apagado, cabeceras de proxy, tracing, staleness, sin republicación
├── application-dev.yaml                     # muestreo 1.0
└── db/migration/V21__scheduler_lock.sql     # nuevo

src/main/java/com/mangateca/api/
├── platform/
│   ├── SharedGenerations.java               # nuevo (API pública): generación catalog/ratings, GET/INCR, pendientes
│   ├── sharedstore/
│   │   ├── SharedStoreConfiguration.java    # nuevo: comprobaciones de arranque, Lettuce REJECT_COMMANDS, scripts
│   │   └── SharedStoreAvailability.java     # nuevo: UP/DOWN, reintento, WARN y métricas, ganchos de recuperación
│   ├── security/
│   │   ├── SharedRateLimiter.java           # nuevo: Lua sliding window + respaldo RateLimiter
│   │   ├── RateLimitFilter.java             # usa SharedRateLimiter
│   │   └── RateLimitedAuthenticationEntryPoint.java # usa SharedRateLimiter
│   ├── scheduling/
│   │   ├── SchedulerLockConfiguration.java  # nuevo: @EnableSchedulerLock, JdbcTemplateLockProvider.usingDbTime
│   │   └── MeteredLockProvider.java         # nuevo: mangateca.scheduler.skipped{task}
│   └── observability/
│       ├── ObservabilityConfiguration.java  # CompositeTaskDecorator (correlación + contexto), predicado de exclusión
│       ├── TracingConfiguration.java        # nuevo: convención sin http.url, manejador que limpia excepciones
│       ├── RedactingTracingObservationHandler.java # nuevo
│       ├── EventPublicationResubmissionJob.java    # nuevo, @SchedulerLock
│       └── EventPublicationCleanupJob.java  # + @SchedulerLock
├── platform/web/ (advice global)            # 500 → marca el error en la observación de servidor
├── catalog/application/CatalogCache.java    # generación desde SharedGenerations; recuperación vacía caché local
├── review/application/RatingCache.java      # ídem
├── review/package-info.java                 # + "platform" en allowedDependencies
├── order/config/OrderExpirationJob.java     # + @SchedulerLock
├── order/config/PaymentIdempotencyCleanupJob.java # + @SchedulerLock
├── order/payment/SimulatedPaymentGateway.java     # observación mangateca.payment.gateway
├── identity/config/RefreshTokenCleanupJob.java    # + @SchedulerLock
├── cart/config/AbandonedCartCleanupJob.java       # + @SchedulerLock
└── mail/EmailSender.java                    # observación mangateca.mail.send

src/test/java/com/mangateca/api/
├── TestcontainersConfiguration.java         # + Redis maestro con contraseña, RedisConnectionDetails por contexto
├── support/TwoInstances.java                # nuevo: arranca un segundo contexto contra la misma BD y Redis
├── platform/sharedstore/SharedStoreStartupIT.java, SharedStoreDegradationIT.java
├── platform/security/MultiInstanceRateLimitIT.java
├── catalog/MultiInstanceCatalogCacheIT.java
├── platform/scheduling/SchedulerLockIT.java
├── order/OrderExpirationMultiInstanceIT.java
├── platform/observability/EventPublicationResubmissionIT.java, TraceStructureIT.java, TraceErrorIT.java,
│   TraceDataHygieneIT.java, TraceLogCorrelationIT.java, TracingExporterUnavailableIT.java, TracingExclusionIT.java
└── platform/ImageConfigurationContractIT.java

docs/
├── adr/ADR-015-container-image.md           # nuevo
├── adr/ADR-016-multi-instance-coordination.md # nuevo
├── adr/ADR-017-distributed-tracing.md       # nuevo
├── adr/ADR-009-catalog-cache.md             # retira el límite de una instancia
├── adr/ADR-004-docker-compose-dev.md        # Redis y Tempo
├── deployment.md                            # nuevo (enlazado desde README.md)
├── security.md                              # cuota conjunta, degradación, cabeceras de proxy
├── observability.md                         # trazas, campos de log, métricas, max() de gauges, reenvío
└── performance.md                           # resultados SC-008 / SC-008a
```

**Structure Decision**: es el monolito modular existente. La infraestructura transversal (almacén
compartido, cuota, bloqueos, trazas) vive en `platform`, en subpaquetes por capacidad. Los demás módulos
solo:
- cambian la fuente de su generación (`catalog`, `review`);
- anotan sus tareas (`order`, `identity`, `cart`);
- añaden una observación (`mail`, `order.payment`).

Los artefactos de despliegue van en la raíz (`Dockerfile`) y en `deploy/`.

## Escenarios semilla (CLAUDE.md)

No se añaden ni modifican escenarios semilla: la feature no introduce entidades, estados, motivos ni
invariantes de negocio. Lo que sí cambia:

- `SeedDataIT` debe seguir pasando con Redis y ShedLock en el contexto.
- La tabla `shedlock` no recibe datos semilla.
- El perfil Maven `container-image` excluye `db/seed/**`, así que la imagen no contiene la semilla
  (FR-001). El jar de desarrollo y pruebas no cambia.
- `docs/seed-data.md` solo añade una nota: la semilla no viaja en la imagen.

## Riesgos y verificaciones abiertas

Cada una se fija con un test o un paso al implementar, no con suposiciones:

- **Starter de OpenTelemetry**:
  - comportamiento sin endpoint OTLP y con endpoint inalcanzable;
  - que no exporta métricas ni logs por OTLP.
  (`TracingExporterUnavailableIT`)
- Nombre de los campos de traza en la salida ECS (`TraceLogCorrelationIT`).
- Autoconfiguración de la observación de Lettuce en Boot 4.1 y ausencia de argumentos en sus pasos
  (`TraceDataHygieneIT`).
- `CompositeTaskDecorator` en Spring Framework 7. Si no está, se compone a mano en
  `ObservabilityConfiguration`.
- Proxies de ShedLock sobre las tareas registradas con `@Bean`: no deben ser `final` (`SchedulerLockIT`).
- Atomicidad del reenvío de Modulith bajo el bloqueo (`EventPublicationResubmissionIT`).
- p95 con Redis, trazas y dos instancias (SC-008, SC-008a; Gatling).

## Complexity Tracking

Sin violaciones de la Constitución.
