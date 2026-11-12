# Implementation Plan: Observability

**Branch**: `016-observability` | **Date**: 2026-11-11 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/016-observability/spec.md`

**Constitución de referencia**: v5.0.0; US3 requiere la v6.0.0 (enmienda R1, PR dedicado previo).

## Summary

Hace observable el backend sin tablas, migraciones ni cambios de dominio, casi todo en el módulo
`platform` (nuevo paquete `platform.observability`):

1. **Correlación** (US1, P1): un filtro de servlet de máxima prioridad acepta o genera `X-Request-Id`,
   lo pone en el MDC (el ECS nativo lo emite) y en la respuesta, y escribe una línea de acceso por
   petición. Un `ResponseBodyAdvice` y el writer de seguridad lo añaden a todo *Problem Details*. Un
   `TaskDecorator` lo propaga a los oyentes asíncronos y un `ObservationHandler` da un id nuevo a cada
   ejecución `@Scheduled` (R2–R7).
2. **Salud** (US2, P1): *health groups* nativos `liveness` (`livenessState`) y `readiness`
   (`readinessState` + `db`), más la versión y el commit en `info` (R8, R9).
3. **Métricas** (US3, P2): `micrometer-registry-prometheus`, endpoint `prometheus` tras una cadena
   HTTP Basic propia del recolector, y contadores de negocio en los servicios de `order` e `identity`
   (R10–R12).
4. **Eventos** (US4, P2): contador de publicados, refresco de completados, pendientes y antigüedad cada
   30 s, log de fallo sin contenido, republicación al reiniciar y limpieza de completadas a los 7 días
   (R6, R13–R15).

**Gobierno**: antes de US3, un PR dedicado enmienda Higiene Operacional y V (v6.0.0) y añade
`ADR-007-observability.md` (R1). Ambos están en la rama `docs/constitution-v6` (commit `3a30c15`, ya en
`origin`). PR #15 abierto; debe fusionarse antes de US3.

## Technical Context

**Language/Version**: Java 25 (LTS), `--release 25`

**Primary Dependencies**: Spring Boot 4.1.2 (Actuator, Micrometer, Security 7, MVC), Spring Modulith
2.1.2 (registro JDBC de publicaciones), springdoc-openapi 3.2.0. **Nuevas** (ADR-007):
`io.micrometer:micrometer-registry-prometheus` (runtime, versión gestionada por Boot) e
`io.github.git-commit-id:git-commit-id-maven-plugin` (build, gestionado por el parent).

**Storage**: PostgreSQL 18. Sin migraciones. Lectura y limpieza de `event_publication` (V1).

**Testing**: JUnit 5 + AssertJ; `@SpringBootTest` + Testcontainers `@ServiceConnection`;
`OutputCaptureExtension` para los logs. El filtro y el *advice* se prueban con `@SpringBootTest` y no
con `@WebMvcTest`: el id debe verse en los rechazos de la cadena de seguridad real, de CORS y del
*error dispatch* del contenedor, que un *slice* no carga. Un unitario sin Spring para la validación del
id. Todo contenedor propio de un test (sondas con la BD pausada, republicación con dos arranques) se
declara como `@Bean @ServiceConnection` (VI). Esperas asíncronas con Awaitility (ya en
`spring-boot-starter-test` 4.1.2).

**Target Platform**: servidor Linux / contenedor OCI, una única instancia, sondeado por un orquestador.

**Project Type**: web-service (monolito modular).

**Performance Goals**: ≤ 5 % de latencia media añadida (SC-007); pendientes detectables en < 1 min
(SC-004: refresco de 30 s + intervalo del recolector ≤ 30 s).

**Constraints**: sin PII, tokens ni query strings en logs y tags (SC-006); credencial del recolector
solo por variable de entorno; contratos 001–011 sin cambios salvo la cabecera y `requestId`; ningún
endpoint de gestión fuera de `health`, `info` y `prometheus`.

**Scale/Scope**: ~12 clases nuevas en `platform.observability`, 1 en `order.application`
(`OrderMetrics`), 6 servicios de aplicación con contadores (5 de `order`, 1 de `identity`), 1 cadena de
seguridad, 7 IT nuevos y 4 ampliados (`CorsIT`, `OpenApiContractIT`, `SeedDataIT`,
`StockLevelInitializerIT`), ~110 operaciones OpenAPI con la cabecera.

No quedan «NEEDS CLARIFICATION»: 4 clarificaciones en la spec y R1–R19 en [research.md](research.md).

## Constitution Check

*GATE: pasar antes de Phase 0. Re-evaluado tras Phase 1. Constitución v5.0.0 (v6.0.0 para US3).*

| # | Regla | Cómo se cumple | Estado |
|---|-------|----------------|--------|
| I | Monolito modular; límites verificados | Código nuevo en `platform`; `order` e `identity` solo usan `MeterRegistry` (framework). Ningún módulo pasa a depender de `platform` (R5). `ModularityTests` | ✅ |
| I | Solo API pública / eventos entre módulos | `platform` lee `event_publication` (tabla de Modulith, no de un módulo) y escucha eventos sin importar sus tipos: filtra por paquete (R13) | ✅ |
| II | Invariantes en el dominio | Sin cambios de dominio | ✅ N/A |
| III | Solo APIs estables | Actuator, Micrometer, `ObservationHandler`, `TaskDecorator`, `AsyncConfigurer`, `CompletedEventPublications`: todas estables | ✅ |
| III | Dependencia nueva con ADR | `micrometer-registry-prometheus` y `git-commit-id-maven-plugin` en ADR-007 (R1), fusionado antes de usarlas | ✅ (gate de orden) |
| III | DTOs/eventos/VOs `record` | `MetricsCollectorProperties` y `ObservabilityProperties` son `record` | ✅ |
| IV | Persistencia | Sin migraciones; la limpieza usa la API de Modulith; `ddl-auto=validate` intacto | ✅ |
| IV | Errores como `ProblemDetail` sin datos internos | Solo se añade `requestId`, opaco y del propio cliente o generado | ✅ |
| IV | OpenAPI documentado | Cabecera y propiedad en `docs/api/openapi.json` (R16, `openapi-delta.md`) | ✅ |
| IV | Nulabilidad | `@NullMarked` en `platform.observability` | ✅ |
| V | Solo JWT; sin filtros manuales de autenticación | `CorrelationIdFilter` no autentica. El recolector usa `httpBasic` nativo: **segundo mecanismo** → enmienda V en v6.0.0 (R1, R11) | ⚠️ requiere enmienda |
| V | Deny-by-default | La cadena del recolector hace `denyAll` sin credencial; la cadena general no cambia | ✅ |
| V | Anónimos limitados | `/actuator/health/**` e `/actuator/info` ya eran anónimos; los probes son subrutas de `health` | ✅ |
| VI | Tests obligatorios | Arquitectura (`ModularityTests`), seguridad crítica (acceso a `prometheus`, credencial ajena, JWT no válido), flujo feliz de correlación y salud | ✅ |
| VI | Testcontainers, sin H2; mocks solo en I/O | Los IT usan PostgreSQL real; el fallo de oyente se provoca con un oyente de prueba, no con mocks | ✅ |
| VI | `-Xlint:all` sin advertencias | Sin APIs deprecadas | ✅ |
| VII | Simplicidad / trade-offs | Ver la tabla de trade-offs abajo | ✅ |
| VII | Sin interfaces especulativas | Solo implementaciones de interfaces del framework (`Filter`, `ResponseBodyAdvice`, `HandlerInterceptor`, `ObservationHandler`, `AsyncConfigurer`, `TaskDecorator`) | ✅ |
| HO | Secretos por entorno | `MANGATECA_OBSERVABILITY_METRICS_PASSWORD`; `toString()` oculto; nunca registrada | ✅ |
| HO | CORS explícito | Se añade `X-Request-Id` a permitidas y expuestas; sin `*` | ✅ |
| HO | **Actuator solo `health` e `info`** | `prometheus` viola la regla vigente → enmienda MAJOR v6.0.0 en PR dedicado (FR-027) **antes** de exponerlo | ⛔ bloquea US3 hasta la enmienda |
| HO | Logging estructurado sin PII | ECS nativo + MDC; prohibiciones verificadas por `ObservabilityPrivacyIT` (R18) | ✅ |
| DoD | Spec/plan/tasks aprobados; OpenAPI; arranque | Sí; `quickstart.md` §1 | ✅ |

**Resultado del gate**: PASA para Phase 0/1 y para US1 y US2. `info` con el commit necesita ADR-007 fusionado. US3 (y la exposición de
`prometheus`) queda **bloqueada** hasta fusionar la enmienda v6.0.0 + ADR-007. No es una desviación
aceptada, sino una precondición de orden (Complexity Tracking).

**Re-evaluación post-diseño**: sin cambios. El diseño no añade tablas, interfaces propias ni
dependencias entre módulos. El único elemento de V/HO pendiente es el ya identificado.

### Trade-offs (VII)

| Elemento | (1) Problema real hoy | (2) Alternativa simple descartada | (3) Coste aceptado |
|---|---|---|---|
| `CorrelationIdFilter` (filtro + línea de acceso) | Id antes de seguridad/CORS para que el 100 % de respuestas lo lleve (SC-002) | Interceptor MVC: no ve los rechazos de seguridad ni CORS | Un filtro más en cada petición |
| `ProblemDetailRequestIdAdvice` | ~30 excepciones en los módulos producen *Problem Details* | Tocar cada excepción o solo `normalize`: no cubre todos los caminos | Un *advice* global por tipo |
| `UserIdMdcInterceptor` | `userId` en logs tras autenticar | Filtro en cada una de las 5 cadenas | Un interceptor |
| `CorrelationTaskDecorator` + `ScheduledTaskCorrelationHandler` | Propagar o generar el id en hilos asíncronos y programados sin que `order` dependa de `platform` | Helper llamado desde cada job: crea dependencia entre módulos | Dos clases de infraestructura |
| `EventListenerFailureLogger` (`AsyncConfigurer`) | El log de Modulith incluye el mensaje de la excepción y no da el módulo de forma limpia | Usar el log de Modulith tal cual: riesgo de datos en el mensaje | Un manejador global para `@Async` |
| `EventPublicationMetrics` (refresco 30 s) | Pendientes, antigüedad y completados sin consultar la BD en cada *scrape* | `spring-modulith-observability`: solo publicados, más dependencia | Una consulta cada 30 s; retraso ≤ 30 s |
| `MetricsSecurityConfiguration` (cadena propia) | Credencial distinta de los usuarios (FR-022) | JWT de una cuenta: mezcla usuarios con el recolector | Una cadena más y la enmienda V |
| `OrderMetrics` (clase concreta en `order.application`) | Cuatro servicios cancelan órdenes con tres motivos (`EXPIRED` aparece en `OrderCancellationService`, `OrderPaymentService`, `OrderExpirationService` y `AdminOrderService`) y todas las series deben existir a 0 desde el arranque | Registrar los contadores en cada servicio: repite en cuatro sitios el alta de las 3 series de `reason` y arriesga etiquetas distintas para el mismo suceso | Una clase más, solo de `order`, sin interfaz |
| Línea INFO en `StockLevelInitializer` | US1-5 exige que las líneas del procesamiento asíncrono lleven el id, y el oyente no escribe ninguna | Probar la propagación solo con un oyente de prueba: no demuestra nada sobre el oyente real que usa el operador | Una línea de log por producto creado |

## Project Structure

### Documentation (this feature)

```text
specs/016-observability/
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/
│   ├── correlation-id.md
│   ├── management-endpoints.md
│   ├── domain-events.md
│   └── openapi-delta.md
├── checklists/
└── tasks.md             # /speckit-tasks
```

### Source Code (repository root)

```text
.specify/memory/constitution.md                       # PR de enmienda: v6.0.0 (R1)
docs/adr/ADR-007-observability.md                     # PR de enmienda (R1)
docs/observability.md                                 # NUEVO: cabecera, probes, métricas, credencial, regla de oyentes
docs/api/openapi.json                                 # regenerado (R16)
pom.xml                                               # micrometer-registry-prometheus, git-commit-id-maven-plugin

src/main/resources/application.yaml                   # management.* (probes, info, exposure), spring.modulith.events.*, logging
src/main/java/com/mangateca/api/platform/
├── observability/                                    # NUEVO, @NullMarked
│   ├── CorrelationId.java                            # validación del valor recibido y generación (R2)
│   ├── CorrelationIdFilter.java                      # cabecera, MDC, atributo, línea de acceso (R2, R7)
│   ├── ProblemDetailRequestIdAdvice.java             # requestId en Problem Details de MVC (R3)
│   ├── UserIdMdcInterceptor.java                     # userId en MDC (R4)
│   ├── CorrelationTaskDecorator.java                 # MDC hacia @Async (R5)
│   ├── ScheduledTaskCorrelationHandler.java          # id por ejecución @Scheduled (R5)
│   ├── EventListenerFailureLogger.java               # AsyncConfigurer con el log de FR-025 (R6)
│   ├── DomainEventCounter.java                       # mangateca.events.published (R13)
│   ├── EventPublicationMetrics.java                  # completed / pending / oldest age (R13)
│   ├── EventPublicationCleanupJob.java               # limpieza a 7 días (R14)
│   ├── ObservabilityProperties.java                  # retention, scheduling.enabled
│   ├── ObservabilityConfiguration.java               # registro de filtro, interceptor, scheduling
│   └── package-info.java
├── security/
│   ├── MetricsSecurityConfiguration.java             # NUEVO: cadena @Order(0) del recolector (R11)
│   ├── MetricsCollectorProperties.java               # NUEVO: record con toString() oculto
│   ├── ProblemDetailsResponseWriter.java             # + requestId (R3)
│   └── SecurityConfiguration.java                    # CORS: X-Request-Id permitida y expuesta (R16)
└── web/
    └── OpenApiConfiguration.java                     # + OpenApiCustomizer (R16)

src/main/java/com/mangateca/api/order/application/
├── OrderMetrics.java                                 # NUEVO: registra las series a 0 y las incrementa
├── OrderCheckoutService.java                         # mangateca.orders.created
├── OrderPaymentService.java                          # mangateca.payments{outcome}, cancelled{expired}
├── OrderCancellationService.java                     # mangateca.orders.cancelled{customer|expired}
├── OrderExpirationService.java                       # mangateca.orders.cancelled{expired}
└── AdminOrderService.java                            # mangateca.orders.cancelled{admin|expired}
src/main/java/com/mangateca/api/identity/application/
└── AuthenticationService.java                        # login.failures, lockouts
src/main/java/com/mangateca/api/inventory/application/
└── StockLevelInitializer.java                        # + una línea INFO con el productId (US1-5)

src/test/java/com/mangateca/api/platform/observability/
├── CorrelationIdTests.java                           # unitario: formato aceptado/rechazado
├── CorrelationIdIT.java                              # US1: cabecera, Problem Details, 401/403/CORS/400, error dispatch, async, scheduled
├── HealthProbesIT.java                               # US2: liveness/readiness, info sin env
├── MetricsEndpointIT.java                            # US3-7: sin credencial, incorrecta, JWT, correcta, no configurada
├── BusinessMetricsIT.java                            # US3-1..6: contadores y tags acotados
├── EventObservabilityIT.java                         # US4: published/completed/pending/age, log de fallo, limpieza, readiness
├── EventRepublicationIT.java                         # US4-5: dos arranques sobre la misma BD (FR-026)
└── ObservabilityPrivacyIT.java                       # SC-006
src/test/java/com/mangateca/api/inventory/StockLevelInitializerIT.java  # idempotencia (FR-026b)
src/test/java/com/mangateca/api/platform/security/CorsIT.java        # + X-Request-Id
src/test/java/com/mangateca/api/platform/web/OpenApiContractIT.java  # contrato regenerado
src/test/java/com/mangateca/api/platform/seed/SeedDataIT.java        # + cero pendientes tras la semilla
src/test/resources/application-test.yaml              # scheduling.enabled=false
```

**Structure Decision**: monolito modular existente. Todo lo transversal va en `platform`, que ya
alberga seguridad, errores web y semilla. Los contadores de negocio viven en el servicio de aplicación
de su módulo, porque cada uno conoce su propio suceso. No cambia ningún `allowedDependencies`.

### Datos semilla (CLAUDE.md, desde la feature 011)

No se añaden ni modifican escenarios semilla: la feature no introduce entidades, estados, motivos ni
migraciones (R19). La verificación que carga la semilla completa (`SeedDataIT`) MUST seguir pasando y
se amplía para afirmar que no quedan publicaciones de eventos pendientes.

### Orden de entrega

1. **PR de enmienda** (rama `docs/constitution-v6`, FR-027): Constitución v6.0.0 + ADR-007, ya redactados.
2. **US1** correlación → **US2** salud + info (requiere ADR-007 por el plugin de git) → **US3**
   métricas (requiere v6.0.0) → **US4** eventos (sus métricas requieren US3; el log de fallo, la
   republicación y la limpieza no).
3. Cierre: `docs/observability.md`, OpenAPI regenerado y `quickstart.md` §1–§6.

## Complexity Tracking

| Violation | Why Needed | Simpler Alternative Rejected Because |
|-----------|------------|-------------------------------------|
| HO «Actuator solo `health` e `info`» (vigente v5.0.0) | FR-017–FR-024 piden métricas legibles por un recolector | No exponer métricas incumple US3; no es una desviación: se resuelve con la enmienda MAJOR v6.0.0 en un PR dedicado **antes** de exponer `prometheus` (FR-027) |
| V «Autenticación MUST ser … JWT» (vigente v5.0.0) | FR-022: credencial propia del recolector, distinta de las cuentas | Un JWT exige una cuenta de usuario o un emisor nuevo; un token estático exige un filtro manual de autenticación (prohibido). Se resuelve en la misma enmienda, acotado a `/actuator/prometheus` |
| Dependencia de build `git-commit-id-maven-plugin` antes de US3 | FR-016a: commit en `info` | Pasar el commit a mano por propiedad de Maven es propenso a olvidos; el ADR-007 se fusiona con la enmienda, antes de la tarea de `info` |
