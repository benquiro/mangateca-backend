---
description: "Task list for 016-observability"
---

# Tasks: Observability

**Input**: Design documents from `/specs/016-observability/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/correlation-id.md](contracts/correlation-id.md),
[contracts/management-endpoints.md](contracts/management-endpoints.md),
[contracts/domain-events.md](contracts/domain-events.md),
[contracts/openapi-delta.md](contracts/openapi-delta.md), [quickstart.md](quickstart.md)

**Constitución**: v6.0.0 (PR #15, ya fusionado en `origin/main` como `c420a22`). T001 la trae a la
rama y, desde ese momento, rige para todas las tareas. T024 y US3 la necesitan de forma explícita.

## Reglas de esta lista

- **Tests (Principio VI)**: solo los que fija el plan:
  - Nuevos: `CorrelationIdTests` (unitario), `CorrelationIdIT`, `HealthProbesIT`, `MetricsEndpointIT`,
    `BusinessMetricsIT`, `EventObservabilityIT`, `EventRepublicationIT` y `ObservabilityPrivacyIT`.
  - Se amplían: `CorsIT`, `OpenApiContractIT` (solo el archivo versionado que compara),
    `StockLevelInitializerIT` y `SeedDataIT`.
  - Sin test de carga (SC-007 es manual, research R17) ni objetivo de cobertura.
- `ModularityTests`, `ApiApplicationTests`, `SchemaDriftIT` y los IT de 001–011 **ya existen**: no se
  genera tarea; corren en cada checkpoint y MUST seguir en verde. Solo cambian sus respuestas en lo que
  marca el contrato: la cabecera `X-Request-Id` y la propiedad `requestId` de los *Problem Details*. Si
  un IT existente compara un *Problem Details* completo y falla solo por `requestId`, se ajusta esa
  aserción y nada más.
- **Test-first**: dentro de cada fase, las tareas `[TEST]` van antes que las que cubren y deben fallar
  (o no compilar) hasta que esa implementación exista.
- **Contexto de los IT**: `@SpringBootTest(webEnvironment = RANDOM_PORT)` +
  `@AutoConfigureRestTestClient` + `@Import(TestcontainersConfiguration.class)` + `RestTestClient`, como
  `SeedDataIT`. Logs con `@ExtendWith(OutputCaptureExtension.class)` y `CapturedOutput`: las líneas son
  JSON ECS, así que las aserciones parsean cada línea con el `ObjectMapper` de Jackson y comparan
  campos, no subcadenas. Las métricas de US3 y US4 se leen del `MeterRegistry` inyectado salvo donde
  la tarea pida `/actuator/prometheus`; así US4 no depende de US3.
- **Base de datos en tests (Constitución VI)**: todo test con BD usa Testcontainers PostgreSQL vía
  `@ServiceConnection`, nunca una URL pasada a mano. Si un test necesita un contenedor propio (T022 (3),
  T034), lo declara como `@Bean @ServiceConnection` en una `@TestConfiguration` con la imagen
  `postgres:18`, como `TestcontainersConfiguration`.
- **Esperas asíncronas**: con Awaitility (`org.awaitility`, incluido en `spring-boot-starter-test`
  4.1.2; ningún test lo usa todavía), nunca con `Thread.sleep`.
- **Programación en tests**: `application-test.yaml` fija
  `mangateca.observability.events.scheduling.enabled: false` (T003). Los IT invocan los métodos de
  refresco y limpieza directamente, como hace hoy `OrderExpirationService` (research R14).
- **Sin PII en logs ni tags** (FR-008, FR-009, FR-020, FR-025, SC-006): nunca query string, cuerpos,
  `Authorization`, `Cookie`, correos, contraseñas, tokens, contenido de eventos ni mensajes de
  excepciones de oyentes. El `userId` (UUID, `sub` del JWT) y el `productId` sí pueden registrarse
  (spec «Assumptions»).
- **Datos semilla (CLAUDE.md)**: la feature no añade entidades, estados, motivos ni migraciones
  (research R19): no hay tarea `[SEED]` ni cambios en `docs/seed-data.md`. `SeedDataIT` se amplía
  (T036) y la verificación que carga la semilla completa MUST pasar antes de cada commit.
- **Archivos que no se modifican**: `db/migration` V1–V10, `db/seed/**`, `GlobalExceptionHandler`,
  `ProblemDetailsErrorController`, las excepciones de los módulos, `OrderSchedulingConfiguration`,
  `OrderExpirationJob` y el comportamiento de cualquier endpoint de `/api/v1/**` (salvo la cabecera y
  `requestId`).

## Format: `- [ ] [ID] [P?] [USn?] [Tipo] Descripción — ruta(s) — requisito / escenario`

- **[P]**: no comparte archivos con otra `[P]` de la misma fase y puede ir en paralelo con ellas una
  vez cumplidas sus dependencias. **Nunca** en tareas que tocan `ObservabilityConfiguration`,
  `application.yaml` o `pom.xml`.
- **[USn]**: historia de `spec.md` (US1–US4).
- **Tipo**: `[TEST]`, `[CODE]`, `[CONFIG]` o `[DOC]`.
- «**Modifica (00n)**» marca un archivo existente de esa feature.
- Abreviaturas de ruta: `main/` = `src/main/java/com/mangateca/api/`,
  `test/` = `src/test/java/com/mangateca/api/`, `obs/` = `main/platform/observability/`,
  `tobs/` = `test/platform/observability/`. Las demás rutas son completas desde la raíz.

---

## Phase 1: Setup

**Purpose**: traer la enmienda v6.0.0 + ADR-007 a la rama y crear el paquete nuevo.

- [X] T001 [CONFIG] Integrar `origin/main` en `016-observability` (`git fetch origin && git merge
  origin/main`; trae `c420a22`, PR #15). Comprobar que `.specify/memory/constitution.md` declara la
  versión 6.0.0 con las reglas enmendadas de Higiene Operacional («`health` …, `info` y `prometheus`»)
  y de V (credencial del recolector solo para `/actuator/prometheus`), y que existe
  `docs/adr/ADR-007-observability.md` con `micrometer-registry-prometheus` y
  `git-commit-id-maven-plugin`. Si falta algo, **parar**: T024 y la Fase 5 quedan bloqueadas. —
  `.specify/memory/constitution.md`, `docs/adr/ADR-007-observability.md` — FR-027; research R1
- [X] T002 [P] [CODE] Crear `package-info.java` del paquete `com.mangateca.api.platform.observability`
  con `@NullMarked` (mismo estilo que `main/platform/security/package-info.java`). —
  `obs/package-info.java` — Constitución IV (nulabilidad)
- [X] T003 [P] [CONFIG] **Modifica (002)** `application-test.yaml`: añadir
  `mangateca.observability.events.scheduling.enabled: false`. — `src/test/resources/application-test.yaml`
  — research R14

---

## Phase 2: Foundational (bloquea US1–US4)

**Purpose**: propiedades y configuración del paquete, donde las historias registran sus beans.

**⚠️ CRITICAL**: ninguna historia empieza antes de cerrar esta fase.

- [X] T004 [CODE] Crear `ObservabilityProperties`, `record` `@ConfigurationProperties("mangateca.observability")`
  con `Events events` y, anidados, `record Events(@DefaultValue("P7D") Duration retention,
  Scheduling scheduling)` y `record Scheduling(@DefaultValue("true") boolean enabled)`. Por defecto
  (data-model §7): `retention` = `P7D`; `scheduling.enabled` = `true`. Sin la parte de métricas (va en
  `MetricsCollectorProperties`, T029). — `obs/ObservabilityProperties.java` — data-model §7; research R14
- [X] T005 [CODE] Crear `ObservabilityConfiguration` (`@Configuration(proxyBeanMethods = false)`,
  `@EnableConfigurationProperties(ObservabilityProperties.class)`) con una clase anidada
  `@Configuration(proxyBeanMethods = false) @EnableScheduling
  @ConditionalOnBooleanProperty(name = "mangateca.observability.events.scheduling.enabled",
  matchIfMissing = true)`. Sin más beans todavía: los añaden T012, T015–T017 y T038–T041. No toca
  `OrderSchedulingConfiguration` (su `@EnableScheduling` coexiste sin conflicto). — `obs/ObservabilityConfiguration.java`
  — research R5, R14; depende de T002, T004

**Checkpoint**: `./mvnw verify` en verde; `ModularityTests` sin violaciones (el paquete nuevo está en
`platform` y no importa tipos de otros módulos).

---

## Phase 3: User Story 1 - Rastrear una petición en los logs (Priority: P1) 🎯 MVP

**Goal**: toda respuesta y todo *Problem Details* llevan `X-Request-Id`; todas las líneas de log de la
petición, de sus oyentes asíncronos y de cada ejecución programada llevan `requestId`; una línea de
acceso por petición, sin datos sensibles.

**Independent Test**: enviar una petición que falle, leer `X-Request-Id` de la respuesta y filtrar la
salida capturada por ese valor: aparecen todas las líneas de la petición (incluida la de
`StockLevelInitializer` si la petición creó un producto) y ninguna de otra petición.

### Tests for User Story 1

- [X] T006 [P] [US1] [TEST] Crear `CorrelationIdTests` (JUnit puro, sin Spring) contra la API de T011:
  (1) acepta `abc-123_x.y`, `A`, y 64 caracteres de `[A-Za-z0-9._-]`; (2) rechaza `null`, `""`, 65
  caracteres válidos, y valores con espacio, `\r`, `\n`, `\t`, `/`, `%`, `:` y `ñ`; (3) `resolve(valor)`
  devuelve el valor si es válido y, si no, uno generado; (4) el generado cumple
  `^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$` y dos llamadas dan valores
  distintos. Debe no compilar hasta T011. — `tobs/CorrelationIdTests.java` — FR-001, FR-002; Edge
  Cases (inyección de líneas); contracts/correlation-id.md «Cabecera»
- [X] T007 [US1] [TEST] Crear `CorrelationIdIT` con los casos HTTP de contracts/correlation-id.md
  «Comportamiento observable»: (1) `GET /api/v1/products` sin cabecera → `X-Request-Id` con UUID v4;
  (2) con `X-Request-Id: abc-123_x.y` → la misma en la respuesta; dos peticiones seguidas con el mismo
  `X-Request-Id: repetido-1` → ambas lo devuelven sin cambios (Edge Cases: la unicidad es
  responsabilidad de quien lo genera); (3) con 65 caracteres válidos y con
  `a\r\nfake` (enviado con el cliente de bajo nivel si `RestTestClient` rechaza la cabecera) → UUID
  nuevo y 200; (4) `GET /api/v1/products/00000000-0000-0000-0000-000000000000` → 404
  `application/problem+json` con `requestId` igual a la cabecera; (5) `GET /api/v1/orders` sin token →
  401 con cabecera y `requestId`; (6) petición con `Origin` no permitido → 403 de CORS con cabecera y
  `requestId`; (7) `POST` de un endpoint autenticado con JSON malformado → 400 con cabecera y
  `requestId`, y `errors` sin cambios si existía; (8) *error dispatch*: una `@TestConfiguration`
  registra un filtro de servlet de prueba, de orden posterior al de T012, que lanza
  `IllegalStateException` solo para `/test/boom` → 500 *Problem Details* con el `requestId` enviado en
  la petición original; (9) `GET /actuator/health` → lleva cabecera. Debe fallar hasta T012–T014. —
  `tobs/CorrelationIdIT.java` — FR-001–FR-004; SC-002; US1 escenarios 1–4; Edge Cases (rechazo previo a
  la lógica)
- [X] T008 [US1] [TEST] **Modifica** `CorrelationIdIT`, `@Nested Logs` con `CapturedOutput`: (1) `GET
  /api/v1/products?page=0&size=5` con `X-Request-Id: log-1` → exactamente una línea del logger
  `com.mangateca.api.access` con `requestId = log-1`, ruta `/api/v1/products`, método `GET`, estado
  `200` y `duration_ms ≥ 0`, y ninguna línea de la salida contiene `size=5`; (2) un 404 de ruta
  inexistente (`/api/v1/nope/123`) → ruta `UNKNOWN`, nunca `/**` ni la ruta concreta (el manejador de
  recursos estáticos `/**` atiende las rutas sin coincidencia, research R7); (3) `GET /actuator/health` y `GET
  /actuator/health/liveness` no generan línea de acceso (FR-009); (4) toda línea con `requestId =
  log-1` pertenece a esa petición y ninguna línea de otra petición del test lo lleva (SC-001);
  (5) petición autenticada como `CUSTOMER` (usuario creado en el test) → la línea de acceso lleva
  `userId` igual al `sub` del token y ninguna línea contiene su correo (FR-008); (6) asíncrono: un
  administrador crea un producto con `X-Request-Id: alta-1`; esperar (Awaitility) a la línea INFO de
  `StockLevelInitializer` (T018) y comprobar `requestId =
  alta-1` (US1-5, FR-006); (7) programado: `@Nested` con `@NestedTestConfiguration(OVERRIDE)`,
  `@SpringBootTest(properties = "mangateca.observability.events.scheduling.enabled=true")` y una
  `@TestConfiguration` con un bean de prueba `@Scheduled(fixedDelay = 200)` que guarda
  `MDC.get("requestId")` en una lista y publica un evento de prueba consumido por un
  `@ApplicationModuleListener` de prueba que guarda también su `MDC.get("requestId")`: tras dos
  ejecuciones, los ids de las ejecuciones son no nulos y distintos entre sí, y el del oyente coincide
  con el de la ejecución que publicó (FR-007). Debe fallar hasta T012, T015–T018. —
  `tobs/CorrelationIdIT.java` — FR-005–FR-009; SC-001; US1 escenarios 1, 2, 5, 7; research R4, R5, R7;
  depende de T007
- [X] T009 [P] [US1] [TEST] **Modifica (011)** `CorsIT`: (1) en una respuesta a un origen permitido,
  `Access-Control-Expose-Headers` contiene `Location`, `Retry-After` **y** `X-Request-Id`; (2) un
  *preflight* `OPTIONS` con `Access-Control-Request-Headers: x-request-id` desde un origen permitido
  responde con `X-Request-Id` (sin distinguir mayúsculas) en `Access-Control-Allow-Headers`. Debe
  fallar hasta T019. — `test/platform/security/CorsIT.java` — FR-010; US1 escenario 6; research R16
- [X] T010 [P] [US1] [TEST] Crear `ObservabilityPrivacyIT` (`CapturedOutput`), parte de logs: registrar un
  usuario con correo `privacy-check@example.com` y contraseña conocida; login fallido; login correcto
  (guardar access y refresh token); `GET /api/v1/users/me` con el token; `GET
  /api/v1/products?email=privacy-check@example.com&token=secret-q`. Afirmar que la salida capturada no
  contiene el correo, la contraseña, el access token, el refresh token, `secret-q` ni `email=`. Debe
  pasar ya en parte; falla si T012 registrara la query string. La parte de tags la añade T027. —
  `tobs/ObservabilityPrivacyIT.java` — FR-008, FR-009; SC-006; US1 escenario 7; research R18

### Implementation for User Story 1

- [X] T011 [P] [US1] [CODE] Crear `CorrelationId` (clase final, sin estado): constantes `HEADER =
  "X-Request-Id"`, `MDC_KEY = "requestId"`, `REQUEST_ATTRIBUTE = "com.mangateca.api.requestId"`;
  `static boolean isValid(@Nullable String)` con `^[A-Za-z0-9._-]{1,64}$` precompilado;
  `static String generate()` = `UUID.randomUUID().toString()`; `static String resolve(@Nullable String
  received)`. Nunca lanza por un valor inválido. — `obs/CorrelationId.java` — FR-001, FR-002;
  data-model §1; research R2
- [X] T012 [US1] [CODE] Crear `CorrelationIdFilter` (`OncePerRequestFilter`): en la petición inicial
  resuelve el id con `CorrelationId.resolve(request.getHeader(HEADER))`; en un *error dispatch* reutiliza
  el del atributo `REQUEST_ATTRIBUTE` (sobrescribe `shouldNotFilterErrorDispatch()` → `false`). Antes de
  `chain.doFilter`: `response.setHeader(HEADER, id)`, atributo de petición y `MDC.put(MDC_KEY, id)`.
  Mide con `System.nanoTime()`. En `finally`: si la ruta no empieza por `/actuator/` y no es un *error
  dispatch*, escribe la línea de acceso INFO con el logger `com.mangateca.api.access` y el API fluido de
  SLF4J (`addKeyValue`): `http.method`, `http.route` (atributo
  `HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE`; `UNKNOWN` si falta **o** vale `/**`, el patrón del
  manejador de recursos estáticos que atiende las rutas sin coincidencia), `http.status` (500 si
  `chain.doFilter` lanzó una excepción, porque el contenedor aún no ha fijado el estado; si no,
  `response.getStatus()`), `duration_ms`; mensaje `"{method} {route} {status}"`; nunca query string,
  cuerpo ni cabeceras. Después `MDC.remove(MDC_KEY)`
  y `MDC.remove("userId")`. Registrarlo en `ObservabilityConfiguration` con un
  `FilterRegistrationBean<CorrelationIdFilter>` de orden `Ordered.HIGHEST_PRECEDENCE`, tipos de
  *dispatcher* `REQUEST`, `ASYNC` y `ERROR`. Comprobar en el test que el 401 de seguridad y el 403 de
  CORS llevan la cabecera (corre antes de `springSecurityFilterChain`). — `obs/CorrelationIdFilter.java`,
  `obs/ObservabilityConfiguration.java` — FR-001, FR-003, FR-005, FR-009; research R2, R7; depende de T011
- [X] T013 [P] [US1] [CODE] Crear `ProblemDetailRequestIdAdvice` (`@RestControllerAdvice`,
  `ResponseBodyAdvice<Object>`): `supports` devuelve `true`; `beforeBodyWrite` solo actúa si
  `body instanceof ProblemDetail pd` y la petición es `ServletServerHttpRequest`: lee el atributo
  `REQUEST_ATTRIBUTE` y, si existe, `pd.setProperty("requestId", id)`. No toca otros cuerpos. Cubre
  `GlobalExceptionHandler`, `ProblemDetailsErrorController` y las `ErrorResponseException` de los
  módulos sin modificarlos. — `obs/ProblemDetailRequestIdAdvice.java` — FR-004; research R3
- [X] T014 [P] [US1] [CODE] **Modifica (002)** `ProblemDetailsResponseWriter`: antes de serializar,
  añadir `requestId` desde el atributo `CorrelationId.REQUEST_ATTRIBUTE` de la petición, si existe.
  Sin otros cambios. — `main/platform/security/ProblemDetailsResponseWriter.java` — FR-003, FR-004;
  research R3
- [X] T015 [US1] [CODE] Crear `UserIdMdcInterceptor` (`HandlerInterceptor`): en `preHandle`, si
  `SecurityContextHolder` tiene un `JwtAuthenticationToken`, `MDC.put("userId", auth.getName())` (el
  `sub`, UUID); nunca lee otros claims. En `afterCompletion`, `MDC.remove("userId")`. Registrarlo en
  `ObservabilityConfiguration` con un bean `WebMvcConfigurer`. La línea de acceso de T012 se escribe
  después de `afterCompletion`: para que lleve `userId`, el interceptor además lo guarda en el atributo
  de petición `com.mangateca.api.userId` y T012 lo añade como par clave-valor `userId` si existe. —
  `obs/UserIdMdcInterceptor.java`, `obs/ObservabilityConfiguration.java`, `obs/CorrelationIdFilter.java`
  — FR-008; research R4; depende de T012
- [X] T016 [US1] [CODE] Crear `CorrelationTaskDecorator` (`TaskDecorator`): captura
  `MDC.getCopyOfContextMap()` en el hilo que envía; en el hilo de ejecución lo instala, añade un
  `requestId` generado si falta, ejecuta y restaura el mapa previo del hilo en `finally`. Declararlo
  como **único** bean `TaskDecorator` en `ObservabilityConfiguration` (Boot lo aplica al
  `applicationTaskExecutor` que usa el `@EnableAsync` de Modulith). Verificar con T008 (6). —
  `obs/CorrelationTaskDecorator.java`, `obs/ObservabilityConfiguration.java` — FR-006, FR-007; research R5
- [X] T017 [US1] [CODE] Crear `ScheduledTaskCorrelationHandler`
  (`ObservationHandler<ScheduledTaskObservationContext>`): `supportsContext` solo para ese tipo;
  `onStart` guarda el `requestId` previo del MDC en el contexto y pone uno generado; `onStop` restaura el
  previo o lo quita. Bean en `ObservabilityConfiguration` (Boot lo registra en el
  `ObservationRegistry`). Verificar con T008 (7). — `obs/ScheduledTaskCorrelationHandler.java`,
  `obs/ObservabilityConfiguration.java` — FR-007; research R5
- [X] T018 [P] [US1] [CODE] **Modifica (004)** `StockLevelInitializer.on(ProductCreated)`: tras
  `createIfAbsent`, una línea INFO `"Stock level initialized for product {}"` con `event.productId()`
  (UUID, no es dato personal). Sin otros cambios. Da a US1-5 y a quickstart §3 una línea que filtrar. —
  `main/inventory/application/StockLevelInitializer.java` — FR-006; US1 escenario 5
- [X] T019 [P] [US1] [CODE] **Modifica (011)** `SecurityConfiguration.corsFilter` (o el bean CORS
  actual): `allowedHeaders` += `X-Request-Id`; `exposedHeaders` = `Location`, `Retry-After`,
  `X-Request-Id`. Usar `CorrelationId.HEADER`. Sin `*`. — `main/platform/security/SecurityConfiguration.java`
  — FR-010; research R16
- [X] T020 [US1] [CODE] **Modifica (011)** `OpenApiConfiguration`: bean `OpenApiCustomizer` que añade
  `components.parameters.RequestId` y `components.headers.RequestId` exactamente como
  contracts/openapi-delta.md («Componentes añadidos»: `pattern` `^[A-Za-z0-9._-]{1,64}$`, `maxLength:
  64`, `required: false`, descripciones literales); en cada operación bajo `/api/v1/**`, el `$ref` al
  parámetro y, en cada respuesta, `headers.X-Request-Id` con el `$ref` a la cabecera; y en el esquema
  `ProblemDetail`, la propiedad `requestId` (`type: string`, `maxLength: 64`). No cambia rutas,
  métodos, códigos ni esquemas de éxito. — `main/platform/web/OpenApiConfiguration.java` — FR-011;
  research R16; contracts/openapi-delta.md
- [X] T021 [US1] [DOC] Regenerar `docs/api/openapi.json` con el procedimiento de la feature 011 (el que
  indica el mensaje de fallo de `OpenApiContractIT`) y comprobar que el diff solo añade lo de
  contracts/openapi-delta.md; `OpenApiContractIT` en verde. — `docs/api/openapi.json` — FR-011;
  depende de T020

**Checkpoint**: T006–T010 en verde; `./mvnw verify` completo en verde (incluidos `SeedDataIT` y los IT
de 001–011); quickstart §3.

---

## Phase 4: User Story 2 - Sondear la salud del servicio (Priority: P1)

**Goal**: `liveness` y `readiness` separados y anónimos; `readiness` cae con la BD y vuelve solo;
`info` con versión y commit.

**Independent Test**: con la BD disponible ambas sondas `UP`; con la BD pausada `readiness` 503 y
`liveness` 200; con la BD reanudada `readiness` 200 sin reiniciar.

### Tests for User Story 2

- [X] T022 [US2] [TEST] Crear `HealthProbesIT`: (1) `GET /actuator/health/liveness` y
  `/actuator/health/readiness` anónimos → 200 `UP`; `readiness` lista `components.db` y
  `components.readinessState`; `liveness` no lista `db`; ninguna respuesta contiene `details`
  (FR-012, FR-013, FR-016, US2-1, US2-5); (2) `AvailabilityChangeEvent.publish(context,
  ReadinessState.REFUSING_TRAFFIC)` → `readiness` 503 `OUT_OF_SERVICE` y `liveness` 200; publicar
  `ACCEPTING_TRAFFIC` → 200 (US2-4); (3) `@Nested` con `@NestedTestConfiguration(OVERRIDE)` que
  redeclara `@SpringBootTest(webEnvironment = RANDOM_PORT, properties =
  {"spring.datasource.hikari.connection-timeout=2000", "spring.datasource.hikari.validation-timeout=1000"})`,
  `@AutoConfigureRestTestClient` e `@Import(PausableDatabase.class)`, **sin** importar
  `TestcontainersConfiguration`. `PausableDatabase` es una `@TestConfiguration` anidada con
  `@Bean @ServiceConnection PostgreSQLContainer postgresContainer()` (`postgres:18`) — contexto y
  contenedor propios, para no pausar el compartido —; el test obtiene el contenedor inyectándolo. Pausar
  el contenedor con
  `DockerClientFactory.instance().client().pauseContainerCmd(id)` → en ≤ 10 s (Awaitility) `readiness`
  503 y `liveness` 200; reanudarlo con `unpauseContainerCmd` → `readiness` 200 en ≤ 30 s, mismo
  contexto (US2-2, US2-3, FR-014, SC-003); (4) `GET /actuator/info` anónimo → `build.version` presente;
  si `git.properties` existe en el classpath, `git.commit.id` presente; nunca claves `env`, `java`,
  `os` ni `process` (FR-016a); (5) `GET /actuator/env`, `/actuator/beans`, `/actuator/metrics` → 401 o
  404, nunca 200 (FR-028). Debe fallar hasta T023–T024. — `tobs/HealthProbesIT.java` — FR-012–FR-016a,
  FR-028; SC-003; US2 escenarios 1–5; contracts/management-endpoints.md

### Implementation for User Story 2

- [X] T023 [US2] [CONFIG] **Modifica (001)** `application.yaml`, bloque `management`:
  `endpoint.health.probes.enabled: true`; `endpoint.health.group.liveness.include: livenessState`;
  `endpoint.health.group.readiness.include: readinessState,db`;
  `health.livenessstate.enabled: true` y `health.readinessstate.enabled: true`. Mantener
  `show-details: never` y `show-components: always`. Ningún indicador de eventos (FR-015). —
  `src/main/resources/application.yaml` — FR-012–FR-016; research R8
- [X] T024 [US2] [CONFIG] **Modifica** `pom.xml`: añadir `io.github.git-commit-id:git-commit-id-maven-plugin`
  sin versión (la gestiona el parent de Boot 4.1.2) con el goal `revision`,
  `generateGitPropertiesFile: true`, `failOnNoGitDirectory: false` y
  `includeOnlyProperties` con expresiones regulares ancladas (el plugin las trata como *regex*:
  `git.commit.id` sin anclar también coincide con `git.commit.id.abbrev`):
  `^git\.branch$`, `^git\.commit\.id$`, `^git\.commit\.id\.abbrev$`, `^git\.commit\.time$`. **Modifica** `application.yaml`: `management.info.git.enabled: true` y
  `management.info.git.mode: simple` (sustituye el `enabled: false` actual); `env`, `java` y `os`
  siguen en `false` y se añade `process.enabled: false`. Verificar `-Xlint:all` sin advertencias. —
  `pom.xml`, `src/main/resources/application.yaml` — FR-016a; research R9; **depende de T001** (ADR-007)

**Checkpoint**: T022 en verde; `./mvnw verify` en verde; quickstart §4.

---

## Phase 5: User Story 3 - Medir el uso y el rendimiento (Priority: P2)

**Goal**: `/actuator/prometheus` tras la credencial del recolector, con métricas HTTP, del proceso, del
pool y de negocio, todas con tags acotados.

**Independent Test**: con la credencial, ejecutar una compra pagada y un pago rechazado y ver subir
`mangateca_orders_placed_total` y `mangateca_payments_total{outcome=…}`; sin ella, 401.

**⚠️ Gate**: no empieza hasta cerrar T001 (Constitución v6.0.0 en la rama).

### Tests for User Story 3

- [X] T025 [P] [US3] [TEST] Crear `MetricsEndpointIT` según contracts/management-endpoints.md
  «Prometheus»: (1) contexto sin `mangateca.observability.metrics.password`: `GET
  /actuator/prometheus` sin `Authorization` y con `Basic metrics:x` → 401 o 403 *Problem Details*, el
  cuerpo no contiene `# HELP`; (2) `@Nested` con `@NestedTestConfiguration(OVERRIDE)` y
  `properties = "mangateca.observability.metrics.password=test-collector-secret"`: sin cabecera → 401
  *Problem Details* con `requestId`; `Basic` con contraseña o usuario incorrectos → 401; `Bearer` con
  el JWT de un administrador (creado en el test) → 401; `Basic metrics:test-collector-secret` → 200,
  `Content-Type` `text/plain` u `application/openmetrics-text`, y contiene las series mínimas de
  «Prometheus»: `http_server_requests_seconds_count`, `jvm_memory_used_bytes`,
  `jvm_threads_live_threads`, `process_uptime_seconds`, `hikaricp_connections_active`,
  `mangateca_orders_placed_total`, `mangateca_payments_total{outcome="approved"}`,
  `mangateca_payments_total{outcome="declined"}`, `mangateca_orders_cancelled_total` para
  `customer`/`expired`/`admin`, `mangateca_auth_login_failures_total`, `mangateca_auth_lockouts_total`,
  `mangateca_events_pending`, `mangateca_events_pending_oldest_age_seconds`; la credencial del
  recolector contra `GET /api/v1/orders` → 401 como sin autenticar; con `CapturedOutput`, la salida no
  contiene `test-collector-secret` y `MetricsCollectorProperties#toString()` tampoco (FR-022).
  Debe fallar hasta T028–T030. — `tobs/MetricsEndpointIT.java` — FR-019, FR-021, FR-022, FR-028;
  US3 escenario 7; research R10, R11
- [X] T026 [P] [US3] [TEST] Crear `BusinessMetricsIT` (lee el `MeterRegistry`; toma el valor antes y
  después de cada acción): (1) al arrancar existen con valor 0 las series de cada `outcome` y cada
  `reason`; (2) checkout + pago aprobado → `mangateca.orders.placed` +1 y
  `mangateca.payments{outcome=approved}` +1 (US3-2); (3) pago rechazado, provocado como lo hace
  `test/order/OrderPaymentIT.java` → `{outcome=declined}` +1 (US3-3); (4) cancelación por el cliente
  → `mangateca.orders.cancelled{reason=customer}` +1; orden vencida cancelada al invocar
  `OrderExpirationService` → `{reason=expired}` +1; cancelación por un administrador →
  `{reason=admin}` +1 (US3-4); (5) inicios fallidos hasta el umbral de bloqueo de `identity` →
  `mangateca.auth.login.failures` + N y `mangateca.auth.lockouts` +1, exactamente una vez (US3-5);
  (6) varias peticiones a `GET /api/v1/products/{id}` con ids distintos → una sola serie
  `http.server.requests` con `uri=/api/v1/products/{id}`; dos rutas inexistentes distintas
  (`/api/v1/nope/1`, `/api/v1/otra/2`) comparten **una única** serie de `uri`, sea cual sea su
  etiqueta (`NOT_FOUND`, `UNKNOWN` o `/**`, según resuelva la convención nativa), y ninguna serie
  contiene `nope` ni `otra` (US3-1, FR-017, Edge Cases). Debe fallar hasta
  T031–T032. — `tobs/BusinessMetricsIT.java` — FR-017, FR-018; SC-005; US3 escenarios 1–5; research R12
- [X] T027 [US3] [TEST] **Modifica** `ObservabilityPrivacyIT`: `@Nested` con la contraseña del
  recolector configurada; tras el flujo de T010, leer `/actuator/prometheus` con la credencial y
  afirmar que ningún valor de tag (`{…="valor"}`) contiene `@` ni coincide con un UUID, y que la
  respuesta no contiene el correo del test (FR-020, US3-6, SC-006). Debe fallar hasta T030. —
  `tobs/ObservabilityPrivacyIT.java` — FR-020; SC-006; US3 escenario 6; research R18; depende de T010

### Implementation for User Story 3

- [X] T028 [US3] [CONFIG] **Modifica** `pom.xml`: dependencia `io.micrometer:micrometer-registry-prometheus`
  con `<scope>runtime</scope>` y sin versión. **Modifica** `application.yaml`:
  `management.endpoints.web.exposure.include: health,info,prometheus` (nada más, FR-028). —
  `pom.xml`, `src/main/resources/application.yaml` — FR-021, FR-028; research R10; depende de T001
- [X] T029 [P] [US3] [CODE] Crear `MetricsCollectorProperties`, `record`
  `@ConfigurationProperties("mangateca.observability.metrics")` con `@DefaultValue("metrics") String
  username` y `@Nullable String password` (vacío o ausente = sin credencial). `toString()` sobrescrito
  que devuelve `MetricsCollectorProperties[username=…, password=***]` o `password=<unset>`; nunca el
  valor. Documentar en el Javadoc la variable `MANGATECA_OBSERVABILITY_METRICS_PASSWORD`. —
  `main/platform/security/MetricsCollectorProperties.java` — FR-022; data-model §7; research R11
- [X] T030 [US3] [CODE] Crear `MetricsSecurityConfiguration` (`@Configuration`,
  `@EnableConfigurationProperties(MetricsCollectorProperties.class)`): bean `SecurityFilterChain`
  `@Order(0)` con `securityMatcher("/actuator/prometheus")`, `csrf` desactivado, sesión `STATELESS`,
  `exceptionHandling` con `ProblemDetailsAuthenticationEntryPoint` y
  `ProblemDetailsAccessDeniedHandler` existentes. Si `password` tiene texto: `httpBasic` con un
  `AuthenticationManager` **local** (`new ProviderManager(new DaoAuthenticationProvider(new
  InMemoryUserDetailsManager(User.withUsername(username).password(encoder.encode(password))
  .roles("METRICS_COLLECTOR").build())))`, con el `PasswordEncoder` existente), asignado con
  `http.authenticationManager(...)` y **no** publicado como bean; `authorizeHttpRequests` →
  `anyRequest().hasRole("METRICS_COLLECTOR")`; el entry point de `httpBasic` es el de *Problem
  Details*. Si no: `anyRequest().denyAll()`. Sin `oauth2ResourceServer` en esta cadena (un `Bearer` no
  autentica). Verificar que las cinco cadenas existentes no cambian su orden ni su comportamiento (IT de
  seguridad de 001–011 en verde). — `main/platform/security/MetricsSecurityConfiguration.java` —
  FR-022; Constitución V (v6.0.0); research R11; depende de T028, T029
- [X] T031 [P] [US3] [CODE] Crear `OrderMetrics` (`@Component`, package-private si lo permite la
  inyección, en `order.application`): recibe `MeterRegistry`; en el constructor registra con valor 0
  `mangateca.orders.placed`, `mangateca.payments` con `outcome` = `approved` y `declined`, y
  `mangateca.orders.cancelled` con `reason` = cada `CancellationReason` en minúsculas (`customer`,
  `expired`, `admin`); métodos `orderCreated()`, `payment(PaymentAttemptResult)` y
  `cancelled(CancellationReason)`. Inyectarlo en `OrderCheckoutService` (tras `orderRepository.save`),
  `OrderPaymentService` (`payment(...)` con el resultado de la pasarela; `cancelled(EXPIRED)` en la
  rama de vencimiento), `OrderCancellationService`, `OrderExpirationService` y `AdminOrderService`: en
  **cada** llamada que pasa una orden a `CANCELLED`, `cancelled(<motivo pasado a order.cancel>)` (hay
  cancelaciones `EXPIRED` en las cuatro, no solo en la expiración). Incremento justo antes del `return`
  o `throw` del caso. Tags solo desde enums (FR-020). Razón de la clase compartida: cuatro servicios
  cancelan con tres motivos, y registrar las series a 0 en un único punto evita duplicarlo (VII). No
  cambia `allowedDependencies` (Micrometer es framework). — `main/order/application/OrderMetrics.java`,
  `main/order/application/OrderCheckoutService.java`, `…/OrderPaymentService.java`,
  `…/OrderCancellationService.java`, `…/OrderExpirationService.java`, `…/AdminOrderService.java` —
  FR-018, FR-020; data-model §5.1; research R12
- [X] T032 [P] [US3] [CODE] **Modifica (002)** `AuthenticationService`: recibe `MeterRegistry`; registra
  en el constructor `mangateca.auth.login.failures` y `mangateca.auth.lockouts` (valor 0). En `login`,
  incrementar `failures` justo antes de **cada** `throw new InvalidCredentialsException()`; en la rama
  de `user.registerFailedLogin(now)`, si `!wasLocked && user.isLocked(now)` tras el registro,
  incrementar también `lockouts`. Sin tags. — `main/identity/application/AuthenticationService.java` —
  FR-018; data-model §5.1; research R12

**Checkpoint**: T025–T027 en verde; `./mvnw verify` en verde; quickstart §5.

---

## Phase 6: User Story 4 - Vigilar los eventos entre módulos (Priority: P2)

**Goal**: contadores de publicados y completados, *gauges* de pendientes y antigüedad, log de fallo
sin contenido, republicación al reiniciar y limpieza a 7 días.

**Independent Test**: un oyente de prueba que falla deja `mangateca.events.pending` en 1 y la
antigüedad > 0 tras el refresco, y produce una única línea ERROR con tipo, módulo y `requestId`.

Las métricas de esta fase se registran en el `MeterRegistry` y no requieren US3 para probarse; solo
su lectura por `/actuator/prometheus` la requiere. El log de fallo, la republicación y la limpieza no
dependen de US3.

### Tests for User Story 4

- [X] T033 [P] [US4] [TEST] Crear `EventObservabilityIT` con una `@TestConfiguration` que declara, en el
  paquete de test `com.mangateca.api.platform.observability`, un `@ApplicationModuleListener` de prueba
  sobre `ProductCreated` que lanza `IllegalStateException("SENTINEL-" + event.productId())` mientras un
  `AtomicBoolean` estático esté activo (por defecto inactivo): (1) un administrador crea un producto →
  `mangateca.events.published{type=ProductCreated}` +1; tras `EventPublicationMetrics.refresh()`,
  `mangateca.events.completed{type=ProductCreated}` +1 (Awaitility hasta que el oyente termine);
  registrar un usuario → `published{type=UserRegistered}` +1 y ningún `completed` para ese tipo
  (US4-1, FR-023); (2) con el oyente que falla activo y `X-Request-Id: evt-fail-1`, crear un producto;
  esperar; `refresh()` → `mangateca.events.pending` = recuento previo + 1 y
  `mangateca.events.pending.oldest.age` > 0 (US4-2, FR-024); (3) en la salida capturada hay
  **exactamente una** línea ERROR con `eventType = ProductCreated`, `module = platform` (paquete del
  oyente de prueba), `exceptionClass = java.lang.IllegalStateException` y `requestId = evt-fail-1`, y
  ninguna línea contiene `SENTINEL-` ni el `productId` (US4-3, FR-025); (4) con la pendiente presente,
  `/actuator/health/readiness` → 200 `UP` (US4-4, FR-015); (5) limpieza: con `JdbcTemplate`, insertar
  en `event_publication` una completada con `completion_date = now() - 8 días`, una completada de hace
  6 días y una pendiente con `publication_date = now() - 8 días`; invocar
  `EventPublicationCleanupJob.run()` → solo desaparece la de hace 8 días; la pendiente y la de 6 días
  siguen; `refresh()` posterior no hace bajar `completed` (US4-6, FR-026a). Desactivar el oyente que
  falla al terminar cada caso. Debe fallar hasta T037–T041. — `tobs/EventObservabilityIT.java` —
  FR-015, FR-023–FR-026a; SC-004; US4 escenarios 1–4, 6; contracts/domain-events.md
- [X] T034 [P] [US4] [TEST] Crear `EventRepublicationIT` (sin `@SpringBootTest`, porque necesita dos
  arranques sobre la misma BD). `SharedDatabase`, una `@TestConfiguration` anidada, declara
  `@Bean(destroyMethod = "") @ServiceConnection PostgreSQLContainer postgresContainer()`, que devuelve
  un contenedor `static` (`postgres:18`) arrancado en `@BeforeAll` y parado en `@AfterAll`.
  `destroyMethod = ""` evita que cerrar el primer contexto pare el contenedor. La conexión llega
  **siempre** por `@ServiceConnection`, nunca por una URL pasada a mano (Constitución VI).
  `FailingProductListener` es una configuración anidada con el `@ApplicationModuleListener` de prueba
  sobre `ProductCreated`, que falla mientras un `AtomicBoolean` estático esté activo. Pasos:
  (1) arrancar con `new SpringApplicationBuilder(ApiApplication.class, SharedDatabase.class,
  FailingProductListener.class).profiles("test").run()`; con el fallo activo, publicar un
  `ProductCreated` creando un producto con el servicio de aplicación de catálogo (sin HTTP);
  (2) comprobar con `JdbcTemplate` 1 fila pendiente en `event_publication`; (3) cerrar el contexto;
  (4) desactivar el fallo; (5) arrancar un segundo contexto igual → en ≤ 10 s (Awaitility) la fila tiene
  `completion_date` no nula y `EventPublicationMetrics.refresh()` deja `pending` en 0 (US4-5, FR-026).
  — `tobs/EventRepublicationIT.java` — FR-026; US4 escenario 5; research R14
- [X] T035 [P] [US4] [TEST] **Modifica (004)** `StockLevelInitializerIT`: invocar
  `StockLevelInitializer.on(...)` dos veces con el **mismo** `ProductCreated` de un producto existente →
  una sola fila en `stock_levels` para ese producto, `quantity = 0`, y ningún movimiento de stock
  (FR-026b, Edge Cases «evento reprocesado»). — `test/inventory/StockLevelInitializerIT.java` —
  FR-026b; research R15
- [X] T036 [P] [US4] [TEST] **Modifica (011)** `SeedDataIT`: tras cargar la semilla completa,
  `SELECT count(*) FROM event_publication WHERE completion_date IS NULL` = 0 (Edge Cases «datos
  semilla», CLAUDE.md). — `test/platform/seed/SeedDataIT.java` — FR-026; research R19

### Implementation for User Story 4

- [X] T037 [US4] [CONFIG] **Modifica** `application.yaml`: `spring.modulith.events.republish-outstanding-events-on-restart:
  true`, `spring.modulith.events.completion-mode: update` y
  `logging.level.org.springframework.modulith.events.support.CompletionRegisteringAdvisor: WARN` con un
  comentario que explique que su línea INFO incluye el mensaje de la excepción. —
  `src/main/resources/application.yaml` — FR-025, FR-026; research R6, R14; contracts/domain-events.md
  «Configuración»
- [X] T038 [US4] [CODE] Crear `EventListenerFailureLogger` (`AsyncConfigurer`, solo
  `getAsyncUncaughtExceptionHandler()`; **no** sobrescribe `getAsyncExecutor()`): registra en ERROR
  `"Fallo al procesar evento {} en el módulo {} ({})"` con `addKeyValue` de `eventType` (nombre simple
  del tipo del primer parámetro del método, o `unknown`), `module` (segmento del paquete de
  `method.getDeclaringClass()` tras `com.mangateca.api.`, o `unknown`) y `exceptionClass` (nombre
  completo de la clase de la excepción). Nunca registra los parámetros, el mensaje ni la traza; la
  traza solo con `log.isDebugEnabled()`. `requestId` llega por el MDC (T016). Bean en
  `ObservabilityConfiguration`. — `obs/EventListenerFailureLogger.java`,
  `obs/ObservabilityConfiguration.java` — FR-025; data-model §2; research R6
- [X] T039 [P] [US4] [CODE] Crear `DomainEventCounter` (`@Component`): `@EventListener` sobre `Object`
  que, si `event.getClass().isRecord()` y el paquete empieza por `com.mangateca.api.`, incrementa
  `mangateca.events.published` con `type` = nombre simple. Ignora los demás objetos (eventos de Spring).
  — `obs/DomainEventCounter.java` — FR-023; data-model §5.1; research R13
- [X] T040 [P] [US4] [CODE] Crear `EventPublicationMetrics` (`@Component`): recibe `JdbcClient` y
  `MeterRegistry`; registra las *gauges* `mangateca.events.pending` y
  `mangateca.events.pending.oldest.age` (unidad `seconds`) sobre `AtomicLong` en memoria (el *scrape*
  nunca consulta la BD). `public void refresh()`, anotado con
  `@Scheduled(fixedDelay = 30, timeUnit = SECONDS)` (solo corre con `@EnableScheduling` activo, T005):
  (a) `count(*)` y `min(publication_date)` de `event_publication WHERE completion_date IS NULL` →
  *gauges* (antigüedad 0 si no hay); (b) `event_type, count(*), max(completion_date)` de las completadas
  con `completion_date > marca` agrupadas por tipo → incrementa `mangateca.events.completed{type=<nombre
  simple del FQCN>}` y avanza la marca al máximo visto. La marca empieza vacía: el primer refresco cuenta todas las
  completadas existentes. Si la consulta lanza
  `DataAccessException`, conserva los valores y registra un WARN `"No se pudieron refrescar las métricas
  de eventos"` sin más datos (contracts/domain-events.md; sin test propio: es un caso borde no crítico,
  Constitución VI). Los tests desactivan la programación, así que la cadencia de 30 s de SC-004 se
  valida a mano (T044). — `obs/EventPublicationMetrics.java` — FR-023, FR-024; SC-004;
  data-model §5.1, §6; research R13
- [X] T041 [P] [US4] [CODE] Crear `EventPublicationCleanupJob` (`@Component`): recibe
  `CompletedEventPublications` y `ObservabilityProperties`; `public void run()` anotado con
  `@Scheduled(cron = "0 15 3 * * *")` llama a
  `deletePublicationsOlderThan(properties.events().retention())` y registra INFO con el número de filas
  borradas si el API lo devuelve (si no, solo que la limpieza terminó). No borra pendientes (lo
  garantiza el API de Modulith; T033 (5) lo fija). — `obs/EventPublicationCleanupJob.java` — FR-026a;
  research R14

**Checkpoint**: T033–T036 en verde; `./mvnw verify` en verde; quickstart §6.

---

## Phase 7: Polish & Cross-Cutting Concerns

- [X] T042 [DOC] Crear `docs/observability.md`: cabecera `X-Request-Id` (formato aceptado, generado,
  presencia, CORS) y cómo filtrar los logs por `requestId`; campos ECS añadidos (data-model §2);
  sondas `liveness`/`readiness` y su uso por un orquestador; `info`; métricas con sus tags
  (data-model §5) y cómo leerlas con `MANGATECA_OBSERVABILITY_METRICS_PASSWORD` (nunca versionada);
  eventos: pendientes, republicación al reiniciar (única instancia), limpieza a 7 días y la
  limitación de que una publicación reprocesada recibe un `requestId` nuevo (research R5); **regla
  para oyentes futuros**: todo `@ApplicationModuleListener` MUST ser idempotente y MUST NOT registrar
  el contenido del evento (FR-026b). Enlazarlo desde el README si este enumera los documentos de
  `docs/`. — `docs/observability.md` — FR-026b; contracts/domain-events.md «Regla para oyentes futuros»
- [X] T043 [TEST] `./mvnw verify` completo: compilación sin advertencias (`-Xlint:all`),
  `ModularityTests` sin violaciones, todos los IT de 001–011 y los de esta feature en verde, y
  `SeedDataIT` sin pendientes (CLAUDE.md: MUST pasar antes del commit). — quickstart §1
- [ ] T044 [DOC] Validación manual de quickstart §2–§6 con `docker compose` y el perfil `dev`, y
  medición de sobrecoste de §7 (SC-007: media de la rama ≤ 1,05 × `main`). En §6, comprobar además la
  cadencia de SC-004: con un oyente que falle (o una publicación pendiente insertada a mano en la BD
  local), `mangateca_events_pending` sube en ≤ 30 s sin invocar nada. Anotar los resultados medidos en
  la descripción del PR. — `specs/016-observability/quickstart.md` — SC-003, SC-005, SC-007
- [X] T045 Revisión con el agente `spec-reviewer` contra `spec.md`, `plan.md` y la Constitución
  v6.0.0, incluida la comprobación de que la semilla sigue cubriendo lo nuevo (aquí: nada nuevo; cero
  pendientes, T036). Corregir lo que bloquee antes del último commit. — CLAUDE.md «Datos semilla»

---

## Phase 8: Correcciones de la revisión Gentle AI (commits 2–4)

Origen: hallazgos no bloqueantes (WARNING y SUGGESTION) de la revisión Gentle AI aprobada de
`61636ba`, `b73a53b` y `e4254b0`. Petición del usuario: «corrige todo los problemas». El commit
`17e7980` no se pudo revisar (excede el presupuesto de contexto del revisor). Semilla: sin
entidades, estados ni migraciones nuevas, no cambia.

- [X] T046 [TEST][CODE] Las métricas de negocio cuentan solo lo confirmado: `OrderMetrics` y
  `DomainEventCounter` incrementan tras el commit si hay transacción (al momento si no); `payment`
  con `switch` exhaustivo; `orderCreated`→`orderPlaced`. Tests: una transacción revertida no
  cuenta; `reason=expired` en cancelar, pagar y transición de admin sobre una orden vencida; series a
  0 en un registro nuevo. — R3-count-before-commit, R4-counter-before-commit,
  R3-published-counted-before-commit, R3-expired-paths-untested, R2/R3/R4-payment-*,
  R2-created-vs-placed-naming, R2/R3-startup-zero-*
- [X] T047 [TEST] `AuthenticationServiceTests`: una contraseña errónea sobre una cuenta ya
  bloqueada no suma `lockouts`; el quinto fallo suma exactamente uno. — R2-dead-wasLocked-guard,
  R2-auth-lockout-guard-removed, R3-lockout-guard-removed-unproved
- [X] T048 [CODE][TEST] Cadena del recolector: verificación de la credencial en tiempo constante y
  sin hash de coste alto (la contraseña es un secreto de alta entropía en memoria, no se almacena);
  WARN al arrancar si no hay contraseña. — R4-scrape-password-hash-cost,
  R1-metrics-basic-unthrottled-hash, R4-silent-deny-when-unset
- [X] T049 [CODE][TEST] `EventPublicationMetrics`: el contador de completadas no repite el
  histórico al arrancar, no pierde completadas con fecha igual o anterior a la marca y no cuenta dos
  veces si la consulta falla a medias; el WARN de refresco lleva la clase de la excepción; explicar
  el mínimo de 1 s. — R4/R3-completed-*, R2-completed-counter-semantics, R4-refresh-warn-no-cause,
  R2-refresh-failure-log-opaque, R2-oldest-age-min-clamp
- [X] T050 [CODE][TEST] `EventListenerFailureLogger`: distinguir el fallo de un oyente de eventos
  del de cualquier otro método `@Async`. — R2-async-handler-misdescribed, R3-async-handler-scope
- [X] T051 [CODE] Constante única del paquete base; explicar por qué la limpieza no registra cuántas
  filas borra. — R2-base-package-duplicated, R2-cleanup-log-vs-task
- [X] T052 [TEST] Higiene de tests: `HealthProbesIT` (git con *assumption* y solo claves del modo
  simple, exposición comprobada con los endpoints registrados, un solo helper, límites con nombre,
  `unpause` que no oculta el fallo), imagen de PostgreSQL compartida, cardinalidad de rutas
  inexistentes demostrada, *fixtures* sin uso, exposición de `mangateca_events_pending` exacta, «+2»
  explicado, filas y bandera estática limpiadas en `finally`, gauge tras republicar comprobada, test
  de idempotencia sin duplicar. — resto de hallazgos de tests
- [X] T053 [DOC] `docs/observability.md`: revisar pendientes antes del primer despliegue con
  republicación, semántica de `mangateca.events.completed` (desde el arranque), entropía de la
  contraseña del recolector. — R1-republish-replay, R2-completed-counter-semantics
- [X] T054 Decidido (el usuario delegó la decisión): Hikari `connection-timeout` 5 s, `validation-timeout` 2 s y `cancelSignalTimeout` 2 en producción, sin `socketTimeout` (cortaría consultas y migraciones largas); límite y compromiso (5 s global) documentados en `docs/observability.md` §3; `DatasourceTimeoutConfigTests` comprueba que `application.yaml` los carga. Antes: límites de BD en producción para que readiness caiga en ≤ 10 s
  (hoy solo el test los fija). — R4-readiness-timeout-test-only, R3-socket-timeout-whole-context

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: sin dependencias. T001 es un gate de T024 y de toda la Fase 5.
- **Foundational (Phase 2)**: depende de T002 y T003; bloquea todas las historias.
- **US1 (Phase 3)**: tras la Fase 2. Es el MVP.
- **US2 (Phase 4)**: tras la Fase 2; independiente de US1 salvo que T022 comprueba sin más la cabecera
  que pone US1 (no la exige). T024 requiere T001.
- **US3 (Phase 5)**: tras la Fase 2 **y** T001. `T027` amplía el archivo de T010 (US1).
- **US4 (Phase 6)**: tras la Fase 2. T033 (3) espera el `requestId` propagado, así que conviene tras
  US1 (T016). Leer sus métricas por HTTP requiere US3; los tests usan el `MeterRegistry`.
- **Polish (Phase 7)**: tras todas las historias.

### Within Each User Story

- `[TEST]` antes que la implementación que cubre, fallando primero.
- `CorrelationId` (T011) → filtro (T012) → interceptor (T015).
- `ObservabilityConfiguration` se edita en serie: T005 → T012 → T015 → T016 → T017 → T038.
- `application.yaml` se edita en serie: T023 → T024 → T028 → T037. `pom.xml`: T024 → T028.
- T020 → T021 (regenerar el contrato después del *customizer*).
- T028 → T029 → T030.

### Parallel Opportunities

- Fase 1: T002 ∥ T003 (T001 aparte, es git).
- US1 tests: T006 ∥ T009 ∥ T010, luego T007 → T008 (mismo archivo).
- US1 código: T011 ∥ T013 ∥ T014 ∥ T018 ∥ T019; T020 → T021 en paralelo con la cadena del filtro.
- US3: T025 ∥ T026; T029 ∥ T031 ∥ T032 (archivos distintos).
- US4: T033 ∥ T034 ∥ T035 ∥ T036; T039 ∥ T040 ∥ T041; T038 en serie (toca
  `ObservabilityConfiguration`).
- US2 y US4 pueden ir en paralelo con US3 si hay más de una persona; con un solo implementador, el
  orden de prioridad P1 → P2.

### Parallel Example: User Story 1

```text
Tests a la vez:   T006 CorrelationIdTests | T009 CorsIT | T010 ObservabilityPrivacyIT
Código a la vez:  T011 CorrelationId | T013 ProblemDetailRequestIdAdvice | T014 ProblemDetailsResponseWriter
                  | T018 StockLevelInitializer | T019 SecurityConfiguration CORS
```

### Parallel Example: User Story 4

```text
Tests a la vez:   T033 EventObservabilityIT | T034 EventRepublicationIT | T035 StockLevelInitializerIT
                  | T036 SeedDataIT
Código a la vez:  T039 DomainEventCounter | T040 EventPublicationMetrics | T041 EventPublicationCleanupJob
```

---

## Implementation Strategy

### MVP First (User Story 1)

1. Fase 1 (incluido T001: la rama queda al día con `main`) y Fase 2.
2. US1 completa → **validar**: quickstart §3 y `./mvnw verify`.
3. Listo para demo: todo error reportable con su `requestId`.

### Incremental Delivery

1. Setup + Foundational + US1 → correlación (MVP).
2. US2 → sondas e `info`.
3. US3 → métricas tras la credencial (requiere v6.0.0, ya en la rama por T001).
4. US4 → eventos, republicación y limpieza.
5. Polish → `docs/observability.md`, verificación completa, medición de SC-007 y revisión.

### Commits sugeridos (agrupados por fase)

1. `feat(platform): add request correlation id to logs, responses and problem details (T001-T021)`
2. `feat(platform): add liveness/readiness probes and build info (T022-T024)`
3. `feat(platform): expose prometheus metrics behind collector credential (T025-T032)`
4. `feat(platform): observe domain event publications and clean up completed ones (T033-T045)`

Cada commit, tras `./mvnw verify` en verde (CLAUDE.md).
