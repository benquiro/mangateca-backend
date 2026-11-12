# Research: Observability

**Feature**: `016-observability` | **Fecha**: 2026-11-11 | **Constitución de referencia**: v5.0.0 (v6.0.0 tras la enmienda R1)

Fuentes verificadas: código del repositorio (2026-11-11), `pom.xml` (Boot 4.1.2, Modulith 2.1.2),
bytecode de `spring-modulith-events-core` 2.1.2, documentación de Spring Boot 4.1 y Spring Modulith 2.1
(Context7). Las afirmaciones marcadas «verificar en implement» se confirman con un test antes de cerrar
la tarea correspondiente.

---

## R1 — Enmienda constitucional y ADR-007

**Decision**: un PR dedicado, previo a la implementación de US3, que:

1. Enmienda *Higiene Operacional*: «Actuator MUST exponer solo `health` (incluidos sus grupos
   `liveness` y `readiness`), `info` y `prometheus`. `health` e `info` son anónimos; `prometheus` MUST
   exigir la credencial del recolector».
2. Enmienda V con una excepción acotada: «La credencial del recolector de métricas (HTTP Basic nativo
   de Spring Security, inyectada por variable de entorno) es el único mecanismo de autenticación
   distinto de JWT; MUST aplicarse solo a `/actuator/prometheus` y MUST NOT dar acceso a ningún otro
   recurso».
3. Sube la Constitución a **v6.0.0** (MAJOR: relaja dos reglas).
4. Añade `docs/adr/ADR-007-observability.md`: `micrometer-registry-prometheus` (runtime) y
   `git-commit-id-maven-plugin` (build), más el mecanismo Basic del recolector.

**Rationale**: FR-027 exige el PR dedicado con ADR antes de exponer capacidades nuevas. Governance
clasifica toda relajación como MAJOR y exige ADR para dependencias. Las historias P1 (US1, US2) y la
información de build no necesitan la enmienda: solo usan `health` e `info`, ya permitidos. El plugin de
git sí es una dependencia nueva de build, así que el ADR debe estar fusionado antes de la tarea de
`info` (ver Complexity Tracking del plan).

**Alternatives considered**: enmendar solo Higiene Operacional (rechazado: V exige JWT como único
mecanismo y un segundo mecanismo sin enmienda sería una violación); exponer métricas sin credencial en
un puerto de gestión separado (rechazado: FR-022 exige credencial, y la red no es un control
verificable desde el código).

---

## R2 — Identificador de correlación: filtro propio, sin trazas distribuidas

**Decision**: `CorrelationIdFilter` (`OncePerRequestFilter`, orden `Ordered.HIGHEST_PRECEDENCE`),
registrado como filtro de servlet en el módulo `platform`, antes de `springSecurityFilterChain` y del
filtro de observación HTTP:

- Lee `X-Request-Id`; lo acepta si cumple `^[A-Za-z0-9._-]{1,64}$` (FR-002). Si no, genera un UUID v4
  en texto.
- Escribe la cabecera de respuesta **antes** de llamar a la cadena (así sobrevive a 401/403 de
  seguridad, a rechazos CORS y a cuerpos malformados, FR-003).
- Pone el valor en el MDC (`requestId`) y en un atributo de la petición
  (`com.mangateca.api.requestId`); limpia el MDC en `finally`.
- Mide la duración y, tras la cadena, registra la línea de acceso (R7).

**Rationale**: el ECS de Spring Boot añade al JSON todo par clave-valor del MDC (doc. Boot 4.1,
*Structured Logging › ECS*), así que basta el MDC para FR-005. El atributo de petición resuelve el
*error dispatch* del contenedor, que ocurre cuando el `finally` ya limpió el MDC. No es un filtro de
autenticación, por lo que no choca con V.

**Alternatives considered**: Micrometer Tracing (rechazado: añade dependencia y propaga `traceparent`
W3C, no `X-Request-Id`; el rastreo distribuido está fuera de alcance); un filtro dentro de cada
`SecurityFilterChain` (rechazado: hay cinco cadenas y no cubriría los rechazos CORS).

---

## R3 — `requestId` en *Problem Details*

**Decision**: dos puntos, ambos en `platform`:

1. `ProblemDetailRequestIdAdvice` (`ResponseBodyAdvice<ProblemDetail>`) añade la propiedad
   `requestId` a todo `ProblemDetail` que escriba MVC: `GlobalExceptionHandler`,
   `ProblemDetailsErrorController` y cualquier `ErrorResponseException` de los módulos.
2. `ProblemDetailsResponseWriter` (fuera de MVC: seguridad y CORS) añade la misma propiedad.

Ambos leen el atributo de petición de R2, no el MDC.

**Rationale**: un único punto en MVC cubre las ~30 excepciones de los módulos sin tocarlas. El
`ResponseBodyAdvice` se aplica también al controlador de error, que sí pasa por MVC.

**Alternatives considered**: añadirlo en `GlobalExceptionHandler.normalize` (rechazado: no cubre
controladores que devuelvan `ProblemDetail` directamente, y duplica el punto con el controlador de
error).

---

## R4 — Usuario autenticado en el MDC

**Decision**: `UserIdMdcInterceptor` (`HandlerInterceptor`, registrado por un `WebMvcConfigurer` de
`platform`) pone `userId` en el MDC si la autenticación es un `JwtAuthenticationToken`. Usa
`getName()`, que es el `sub` del token, el UUID del usuario (`AccessTokenIssuer` fija
`.subject(userId.toString())`). Lo quita en `afterCompletion`. Nunca lee el claim de correo (FR-008).

**Rationale**: corre después de las cadenas de seguridad y antes del controlador, sin modificar cinco
`SecurityFilterChain`.

**Alternatives considered**: un filtro añadido a cada cadena tras `BearerTokenAuthenticationFilter`
(rechazado: cinco puntos de registro para el mismo dato).

---

## R5 — Propagación a trabajo asíncrono y programado

**Decision**:

- **Asíncrono** (`@ApplicationModuleListener`): un bean `TaskDecorator` (`CorrelationTaskDecorator`)
  copia el MDC del hilo que envía la tarea y lo restaura al terminar. Si el MDC no tiene `requestId`
  (por ejemplo, la republicación al arrancar), genera uno nuevo. Boot aplica el `TaskDecorator` único
  al `applicationTaskExecutor`, el que usa el `@EnableAsync` que activa Modulith
  (`EventPublicationAutoConfiguration$AsyncEnablingConfiguration`, verificado en el bytecode 2.1.2).
- **Programado** (`@Scheduled`): `ScheduledTaskCorrelationHandler`, un
  `ObservationHandler<ScheduledTaskObservationContext>` que en `onStart` pone un `requestId` nuevo en
  el MDC y en `onStop` lo quita. Spring 6.1+ crea una observación por ejecución de `@Scheduled` cuando
  el registrar tiene `ObservationRegistry`. **Verificado (2026-11-11)**: en Spring Framework 7.0.10,
  `ScheduledMethodRunnable` recibe un `Supplier<ObservationRegistry>` y envuelve cada `run()` en un
  `ScheduledTaskObservationContext`. Boot 4.1.2 lo conecta con
  `ScheduledTasksObservationAutoConfiguration` (`spring-boot-micrometer-observation`, ya en el
  classpath por Actuator). Boot registra en el `ObservationRegistry` los beans `ObservationHandler`.
- La tarea asíncrona hereda el id del trabajo programado (FR-007) por el mismo `TaskDecorator`.

**Rationale**: ningún módulo de negocio depende de `platform` hoy (`allowedDependencies` de `order`,
`cart` e `inventory` no lo incluyen). Con estos dos mecanismos, `OrderExpirationJob` no cambia y
`StockLevelInitializer` no necesita ningún código de propagación. Solo se le añade una línea INFO con
el `productId` (verificado el 2026-11-11: hoy no registra nada), para que US1-5 tenga una línea del
oyente real que comprobar y el operador vea el procesamiento (plan, tabla de trade-offs).

**Limitación documentada**: una publicación reprocesada **al reiniciar** no conserva el `requestId`
original, porque no se persiste (Key Entities). Recibe uno nuevo. FR-025 se cumple en el fallo
original, que ocurre en el hilo asíncrono con el MDC copiado.

**Alternatives considered**: llamar a un helper `CorrelationId.runWithNew(...)` en cada job
(rechazado: crea la dependencia `order → platform`); `ContextPropagatingTaskDecorator` (rechazado:
requiere la librería `context-propagation` y no genera ids nuevos).

---

## R6 — Fallos de oyentes de eventos (FR-025)

**Decision**: `EventListenerFailureLogger` implementa `AsyncConfigurer` y solo devuelve un
`AsyncUncaughtExceptionHandler`; el ejecutor sigue siendo el de Boot. Ante un fallo en un método
`@Async` registra en ERROR:

`Fallo al procesar evento {eventType} en el módulo {module} ({exceptionClass})`

- `eventType`: nombre simple del tipo del primer parámetro.
- `module`: segmento del paquete tras `com.mangateca.api.` de la clase que declara el oyente.
- `requestId`: llega por el MDC del hilo (R5).
- No registra los parámetros, el mensaje ni la traza de la excepción. La traza sale solo en DEBUG.

Además, `logging.level.org.springframework.modulith.events.support.CompletionRegisteringAdvisor: WARN`
silencia la línea INFO de Modulith «Invocation of listener {} failed with message {}». Esa línea
incluye el mensaje de la excepción (puede llevar datos SQL) y el identificador del oyente con su firma.
Con DEBUG, Modulith registra la excepción completa.

**Rationale**: verificado en el bytecode de Modulith 2.1.2 (2026-11-11).
`CompletionRegisteringMethodInterceptor.invoke` llama a `handleFailure` y relanza la excepción
(`athrow`) cuando el oyente no devuelve `CompletableFuture`. `handleFailure` registra en INFO, o en
DEBUG con la traza. La excepción relanzada llega al `AsyncUncaughtExceptionHandler`, porque los
oyentes `@ApplicationModuleListener` devuelven `void`. El test de US4 escenario 3 lo fija. El mensaje
de la excepción puede contener valores de columnas, así que se omite.

**Alternatives considered**: depender del log de Modulith (rechazado: incluye el mensaje de la
excepción y no da el módulo de forma limpia).

---

## R7 — Línea de acceso por petición (FR-009)

**Decision**: la escribe `CorrelationIdFilter` tras la cadena, en INFO, con el logger
`com.mangateca.api.access` y pares clave-valor del API fluido de SLF4J: `http.method`, `http.route`,
`http.status`, `duration_ms`. Más `requestId`, que llega por el MDC.

- `http.route` = atributo `HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE`, o `UNKNOWN` cuando no hay
  plantilla (rechazo antes del `DispatcherServlet`) **o** la plantilla es `/**`. La aplicación no
  desactiva `spring.web.resources.add-mappings` (springdoc sirve la interfaz de Swagger), así que el
  manejador de recursos estáticos `/**` atiende toda ruta sin coincidencia y fija ese patrón en los
  404. Se normaliza a `UNKNOWN` en el filtro en vez de desactivar los recursos estáticos.
- `http.status` = `response.getStatus()`, salvo si la cadena lanzó una excepción: entonces `500`,
  porque el contenedor fija el estado después de que el filtro termine.
- Se omiten las rutas `/actuator/**` (las sondas y la lectura de métricas).
- Nunca se registran query string, cuerpo ni cabeceras.

**Alternatives considered**: el access log de Tomcat (rechazado: no es ECS, incluye query string y no
conoce la plantilla de ruta); un `ObservationHandler` de `http.server.requests` (rechazado: más
indirección para el mismo dato).

---

## R8 — Comprobaciones de salud (US2)

**Decision** (solo configuración):

```yaml
management.endpoint.health.probes.enabled: true
management.endpoint.health.group.liveness.include: livenessState
management.endpoint.health.group.readiness.include: readinessState,db
management.health.livenessstate.enabled / readinessstate.enabled: true
```

- La disponibilidad incluye `readinessState` (`REFUSING_TRAFFIC` hasta `ApplicationReadyEvent`,
  FR-014 arranque) y `db` (se recupera sola, FR-014). La vida incluye solo `livenessState` (FR-013).
- Ningún indicador de eventos pendientes entra en ningún grupo (FR-015).
- `show-components: always` y `show-details: never` se mantienen; los grupos los heredan (FR-016).
- Rutas `/actuator/health/liveness` y `/actuator/health/readiness`, ya anónimas por el `permitAll` de
  `/actuator/health/**`. Responden 200 `UP` o 503 `DOWN`/`OUT_OF_SERVICE`.

**Rationale**: los probes son *health groups* nativos (doc. Boot 4.1, *Kubernetes Probes*). Se
habilitan de forma explícita para no depender de la detección de Kubernetes.

**Alternatives considered**: un indicador propio de base de datos (rechazado: `db` ya existe).

---

## R9 — Información de build (FR-016a)

**Decision**: `git-commit-id-maven-plugin` (versión gestionada por el parent de Boot 4.1.2) más
`management.info.git.enabled: true` con `mode: simple`, y `build-info` (ya configurado en el
`pom.xml`). Se mantienen desactivados `env`, `java` y `os`. `/actuator/info` muestra `build.version`,
`build.time` y `git.commit.id`/`git.commit.time`/`git.branch`. Con `failOnNoGitDirectory=false`, un
build sin `.git` sigue funcionando y omite `git`.

**Alternatives considered**: pasar el commit por propiedad de Maven a `build-info` (rechazado: paso
manual propenso a olvidos).

---

## R10 — Métricas HTTP y del proceso (FR-017, FR-019, FR-021)

**Decision**: añadir `io.micrometer:micrometer-registry-prometheus` (versión gestionada) y exponer
`prometheus`. Se usan las métricas nativas:

- `http_server_requests_seconds` con tags `method`, `uri` (plantilla; sin coincidencia, una única
  etiqueta: `NOT_FOUND`, `UNKNOWN` o `/**` si la resuelve el manejador de recursos estáticos, ver R7),
  `status`, `outcome` (clase de estado) y `exception`. Todos acotados (FR-017). El test exige una única
  serie para todas las rutas inexistentes, no un valor concreto de la etiqueta (verificar en implement).
- `jvm_*`, `process_*`, `system_cpu_*`, `process_uptime_seconds` y `hikaricp_connections_*` (FR-019).

No se tocan `http.server.requests` ni sus tags: la convención por defecto ya cumple FR-017 y FR-020.

**Alternatives considered**: OTLP push (rechazado: el spec pide lectura periódica por un recolector,
FR-021).

---

## R11 — Credencial del recolector (FR-022)

**Decision**: `MetricsSecurityConfiguration` en `platform`, cadena `@Order(0)` con
`securityMatcher("/actuator/prometheus")`:

- Si `mangateca.observability.metrics.password` (env `MANGATECA_OBSERVABILITY_METRICS_PASSWORD`)
  tiene texto: `httpBasic` con un `AuthenticationManager` **local** (`ProviderManager` +
  `DaoAuthenticationProvider` sobre un `InMemoryUserDetailsManager` con el usuario `metrics`, cuya
  contraseña se codifica con el `PasswordEncoder` delegante al arrancar) y
  `hasRole("METRICS_COLLECTOR")`.
- Si no: `denyAll()`. Las métricas quedan inaccesibles.
- El usuario se puede cambiar con `mangateca.observability.metrics.username` (por defecto `metrics`).
- Las respuestas 401/403 usan `ProblemDetailsAuthenticationEntryPoint` y
  `ProblemDetailsAccessDeniedHandler`, sin revelar métricas.
- La propiedad es un `record` `@ConfigurationProperties` con `toString()` que oculta la contraseña.

**Rationale**: el `AuthenticationManager` local evita publicar un `UserDetailsService` global, que
cambiaría la autoconfiguración de las demás cadenas. El rol `METRICS_COLLECTOR` no es un rol de usuario
(V solo limita los roles de usuarios a `CUSTOMER`/`ADMIN`); la enmienda R1 lo deja explícito.

**Alternatives considered**: un JWT emitido para el recolector (rechazado: necesitaría una cuenta de
usuario o un emisor nuevo, y el spec pide una credencial distinta de las cuentas); un token *bearer*
estático en un filtro propio (rechazado: V prohíbe filtros manuales de autenticación).

---

## R12 — Contadores de negocio (FR-018)

**Decision**: cada módulo incrementa sus contadores con `MeterRegistry` (nombres en `data-model.md`).
En `order`, una clase concreta `OrderMetrics` (`order.application`) registra las series a 0 al
arrancar y ofrece `orderCreated()`, `payment(PaymentAttemptResult)` y `cancelled(CancellationReason)`.
La usan los cinco servicios. En `identity`, `AuthenticationService` registra e incrementa sus dos
contadores directamente.

| Contador | Dónde | Tags |
|---|---|---|
| `mangateca.orders.created` | `OrderCheckoutService` tras guardar | — |
| `mangateca.payments` | `OrderPaymentService` | `outcome` = `approved` \| `declined` |
| `mangateca.orders.cancelled` | **Toda** llamada a `order.cancel(...)`: `OrderCancellationService` (`CUSTOMER` y `EXPIRED`), `OrderPaymentService` (`EXPIRED`), `OrderExpirationService` (`EXPIRED`) y `AdminOrderService` (`ADMIN` y `EXPIRED`) | `reason` = el `CancellationReason` pasado a `cancel`, en minúsculas: `customer` \| `expired` \| `admin` |
| `mangateca.auth.login.failures` | `AuthenticationService.login`, en cada `InvalidCredentialsException` | — |
| `mangateca.auth.lockouts` | `AuthenticationService.login`, cuando `registerFailedLogin` deja la cuenta bloqueada | — |

El incremento ocurre justo antes del `return` o del `throw` del caso, dentro de la transacción. Un
rollback posterior al incremento (fallo del commit) sobrecontaría en uno; se acepta.

**Rationale**: KISS (VII). Micrometer es framework, no otro módulo: no cambia `allowedDependencies`.
Los tags vienen de enums cerrados (FR-020). `OrderMetrics` existe porque `EXPIRED` se asigna en cuatro
servicios: verificado en el código el 2026-11-11 (`OrderCancellationService:51`,
`OrderPaymentService:59`, `OrderExpirationService:79`, `AdminOrderService:101`). Dar de alta las tres
series en cada uno duplicaría ese código cuatro veces (trade-off en el plan).

**Alternatives considered**: contar desde eventos de dominio (rechazado: no existen eventos de orden ni
de pago, y crearlos solo para métricas es especulativo); `TransactionSynchronization.afterCommit`
(rechazado: complejidad para un desvío despreciable).

---

## R13 — Métricas de eventos entre módulos (FR-023, FR-024, SC-004)

**Decision** en `platform`:

- **Publicados**: `DomainEventCounter`, un `@EventListener` sobre `Object` que solo cuenta los objetos
  `record` cuyo paquete empieza por `com.mangateca.api.`. Contador `mangateca.events.published` con tag
  `type` = nombre simple. Cuenta todos los eventos de dominio, tengan o no oyente.
- **Completados, pendientes y antigüedad**: `EventPublicationMetrics`, refrescado cada 30 s con un
  `@Scheduled`, consulta `event_publication` con `JdbcClient`:
  - `mangateca.events.completed{type}`: contador que se incrementa con las filas con
    `completion_date > marca`; la marca es el máximo `completion_date` visto. Es monótono aunque la
    limpieza borre filas, porque la limpieza solo toca filas de más de 7 días.
  - `mangateca.events.pending`: *gauge* = filas con `completion_date IS NULL`.
  - `mangateca.events.pending.oldest.age`: *gauge* en segundos = `now − min(publication_date)` de las
    pendientes, 0 si no hay.
  - Si la consulta falla (BD caída), conserva los últimos valores y registra un WARN sin datos. Es
    un caso borde no crítico que la spec no pide probar: sin test propio (VI).
- Las *gauges* leen valores en memoria; el *scrape* nunca consulta la BD.

**Rationale**: 30 s de refresco más el intervalo del recolector cumplen SC-004 (< 1 min) con un
recolector de ≤ 30 s. `spring-modulith-observability` solo da contadores de publicados, como un medidor
por tipo, y añade observaciones de módulos que no se piden. Habría que completarlo igualmente.

**Alternatives considered**: `spring-modulith-observability` (rechazado arriba); *gauges* que consultan
la BD en cada *scrape* (rechazado: acopla el *scrape* a la BD y falla con ella caída).

---

## R14 — Republicación y limpieza (FR-026, FR-026a)

**Decision**:

- `spring.modulith.events.republish-outstanding-events-on-restart: true` (FR-026). El despliegue es una
  única instancia; la advertencia multi-instancia de Modulith no aplica y queda en el ADR.
- `spring.modulith.events.completion-mode: update` (por defecto, explícito).
- `EventPublicationCleanupJob` en `platform`: `@Scheduled(cron = "0 15 3 * * *")` llama a
  `CompletedEventPublications.deletePublicationsOlderThan(Duration.ofDays(7))`. Solo borra completadas
  (FR-026a). Retención configurable con `mangateca.observability.events.retention` (por defecto `P7D`).
- `@EnableScheduling` en la configuración de `platform` con la propiedad
  `mangateca.observability.events.scheduling.enabled` (por defecto `true`, `false` en tests). Los IT
  invocan los métodos directamente, igual que hace `OrderExpirationService` (R7 de la feature 007).
  Por eso la cadencia de 30 s de SC-004 se valida a mano (quickstart §6).
- La republicación al reiniciar (US4-5) se prueba con `EventRepublicationIT`: dos arranques de la
  aplicación sobre el mismo contenedor, declarado como `@Bean(destroyMethod = "") @ServiceConnection`
  para que cerrar el primer contexto no lo pare (VI).

**Alternatives considered**: `completion-mode: delete` (rechazado: pierde la ventana de 7 días que pide
la clarificación); limpieza en SQL propio (rechazado: la API de Modulith ya lo hace).

---

## R15 — Idempotencia de oyentes (FR-026b)

**Decision**: el único oyente, `StockLevelInitializer`, ya es idempotente: `createIfAbsent` más la
tolerancia de la FK. Se añade un test que procesa dos veces el mismo `ProductCreated` y comprueba una
sola fila de stock con cantidad 0. La regla queda en `docs/` (sección de eventos) para oyentes futuros.

---

## R16 — CORS y contrato OpenAPI (FR-010, FR-011)

**Decision**:

- `SecurityConfiguration.corsFilter`: `allowedHeaders` += `X-Request-Id`; `exposedHeaders` =
  `Location`, `Retry-After`, `X-Request-Id`.
- `OpenApiConfiguration`: un `OpenApiCustomizer` añade a cada operación el parámetro de cabecera
  opcional `X-Request-Id` (`components/parameters/RequestId`) y la cabecera de respuesta
  (`components/headers/RequestId`) en cada respuesta. También añade `requestId` (string,
  `maxLength: 64`) al esquema `ProblemDetail`.
- Se regenera `docs/api/openapi.json`; `OpenApiContractIT` detecta la desviación.

---

## R17 — Rendimiento (SC-007)

**Decision**: no se añade un test de carga automatizado. El `quickstart.md` incluye una medición
manual: 1 000 peticiones `GET /api/v1/products` con y sin la feature (rama `main` vs. esta rama),
comparando la media. Coste esperado: un filtro, un *advice* y la observación HTTP nativa, del orden de
microsegundos.

**Alternatives considered**: JMH o Gatling en el build (rechazado: dependencia nueva y VI no lo exige).

---

## R18 — Pruebas de no fuga de datos (SC-006)

**Decision**: `ObservabilityPrivacyIT` (`@SpringBootTest` + Testcontainers + `OutputCaptureExtension`):

- Hace login fallido y correcto, `GET` con query `?email=...&token=...` y una petición autenticada.
- Afirma que la salida capturada no contiene el correo, la contraseña, el access token, el refresh
  token ni la query string.
- Lee `/actuator/prometheus` con la credencial y afirma que ningún valor de tag contiene `@` ni un UUID.

---

## R19 — Datos semilla

**Decision**: sin escenarios semilla nuevos ni cambios. No hay entidades, estados ni motivos nuevos. La
semilla se carga por SQL (Flyway), no publica eventos y no deja publicaciones pendientes. `SeedDataIT`
se amplía con una aserción: tras cargar la semilla, `event_publication` no tiene filas pendientes.
