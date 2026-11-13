---
description: "Task list for 020-security-hardening"
---

# Tasks: Security Hardening

**Input**: Design documents from `/specs/020-security-hardening/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/http-hardening.md](contracts/http-hardening.md),
[contracts/dependency-scan.md](contracts/dependency-scan.md), [quickstart.md](quickstart.md)

**Constitución**: v6.0.0

## Reglas de esta lista

- **Tests (Principio VI)**: solo los obligatorios y los que fija el plan:
  - Lógica del límite como tests unitarios sin Spring, con `Clock` controlado (único mock permitido):
    ventana deslizante, `Retry-After`, primer rechazo, barrido, métrica y concurrencia.
  - Validación en constructores compactos (`RateLimitProperties`, `ClientKey`) y de
    `CorsProperties.requireProductionOrigins()`.
  - Seguridad: un test por escenario Given-When-Then de `spec.md` (tabla «Trazabilidad escenarios →
    tests»), más FR-006, FR-007, FR-008, FR-008a, tokens inválidos y proxy de confianza.
  - Sin tests de getters ni de records sin validación. Sin objetivo de cobertura.
- `ModularityTests`, `ApiApplicationTests`, `OpenApiContractIT`, `CorsIT`, `SecurityIT` y
  `SeedDataIT` **ya existen**: corren en cada checkpoint y MUST seguir en verde (FR-022).
- **Test-first**: dentro de cada fase, las tareas `[TEST]` van antes que las de implementación que
  cubren y deben fallar (o no compilar) hasta que esa implementación exista.
- **IT del límite y de cabeceras**: `@SpringBootTest` + `@AutoConfigureMockMvc` +
  `@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class})` + `MockMvc`.
  Cada cliente simulado usa su propia dirección con un `RequestPostProcessor` que fija
  `request.setRemoteAddr(...)` (una dirección distinta y aleatoria por test, p. ej. `10.<r>.<r>.<r>`),
  porque el contexto y los contadores se comparten entre los tests de la clase. Los tokens se acuñan
  con `TestSecurityConfiguration.TestTokens` (ya existe). Las cuotas bajas se fijan con
  `@TestPropertySource` en la propia clase (contexto propio).
- **IT del proxy**: `@SpringBootTest(webEnvironment = RANDOM_PORT)` + `@AutoConfigureRestTestClient`
  (como `CorsIT`), porque solo Tomcat real aplica `RemoteIpValve`.
- **Perfil `test`**: el `pom.xml` lo activa en todos los tests; `application-test.yaml` fija cuotas
  de `100000` y activa springdoc (T001). Las reglas de producción se prueban sin perfiles en T022
  y con propiedades explícitas en T017.
- **Nombres fijos** (contratos):
  - Paquete: `com.mangateca.api.platform.security`, visibilidad de paquete salvo
    `RateLimitProperties` (público).
  - Propiedades: `mangateca.rate-limit.auth-requests-per-minute` (defecto `10`),
    `mangateca.rate-limit.general-requests-per-minute` (defecto `120`).
  - Métrica: `mangateca.rate_limit.rejections` (contador; se publica como
    `mangateca_rate_limit_rejections_total`), única etiqueta `quota` = `auth` | `general`.
  - Logger: `com.mangateca.api.ratelimit`, `INFO`, mensaje `Cuota de peticiones agotada`, claves
    `rate_limit.quota` y `url.path` (ruta sin query string); el `requestId` llega por MDC.
  - 429: `type` `about:blank`, `title` `Too Many Requests`, `detail`
    `Demasiadas peticiones. Vuelva a intentarlo más tarde.`, `instance`, `requestId`, cabecera
    `Retry-After` entera ≥ 1.
- **Sin PII** (FR-008, FR-008a): ni la dirección, ni el `sub`, ni el correo, ni el token aparecen en
  logs, métricas ni respuestas. `ClientKey` nunca se registra.
- **Sin APIs deprecadas** (`-Xlint:all` + `failOnWarning`): usar `permissionsPolicyHeader(...)`,
  nunca `permissionsPolicy(...)` (research R6).
- **Cinco cadenas de seguridad** (research, estado del código): principal (`SecurityConfiguration`),
  `/actuator/prometheus` (`MetricsSecurityConfiguration`, `@Order(0)`), autenticación
  (`IdentitySecurityConfiguration`, `@Order(1)`), catálogo público (`CatalogSecurityConfiguration`,
  `@Order(2)`) y disponibilidad de stock (`InventorySecurityConfiguration`, `@Order(3)`). Filtro y
  cabeceras llegan a las cinco con **un único** bean `Customizer<HttpSecurity>` en
  `SecurityConfiguration` (research R3, R6). Ningún módulo importa `platform.security` (Modulith).
  Solo la cadena principal valida tokens: en las otras, la clave es siempre la dirección (FR-003).
- **Archivos que no se modifican** (plan): `MetricsSecurityConfiguration`,
  `IdentitySecurityConfiguration`, `CatalogSecurityConfiguration`, `InventorySecurityConfiguration`,
  `ProblemDetailsResponseWriter`,
  `ProblemDetailsAuthenticationEntryPoint`, `ProblemDetailsAccessDeniedHandler`,
  `ProblemDetailsCorsProcessor`, `CorrelationIdFilter`, `JwtKeyConfiguration`, migraciones y semilla.
- **Datos semilla** (CLAUDE.md): esta feature no añade ni cambia entidades, estados, motivos,
  invariantes ni migraciones, así que **no hay tarea de semilla**. `SeedDataIT` MUST seguir en verde
  antes de cada commit y el quickstart §2.5 comprueba SC-007.
- **Fuera de alcance** (spec): varias instancias, compilar y ejecutar tests en CI,
  `Cross-Origin-Opener-Policy` / `Cross-Origin-Resource-Policy`, cabeceras `X-RateLimit-*`.

## Format: `- [ ] [ID] [P?] [USn?] [Tipo] Descripción — ruta(s) — requisito / escenario`

- **[P]**: no comparte archivos con otra `[P]` de la misma fase y puede ir en paralelo con ellas
  **una vez cumplidas sus dependencias**. Nunca en tareas que tocan `SecurityConfiguration.java`.
- **[USn]**: historia de `spec.md` (US1–US5).
- **Tipo**: `[TEST]`, `[CODE]`, `[CONFIG]`, `[CI]` o `[DOC]`.
- «**Modifica (NNN)**» marca un archivo existente de la feature NNN.
- Abreviaturas de ruta: `sec/` = `src/main/java/com/mangateca/api/platform/security/`,
  `tsec/` = `src/test/java/com/mangateca/api/platform/security/`,
  `web/` = `src/main/java/com/mangateca/api/platform/web/`,
  `tweb/` = `src/test/java/com/mangateca/api/platform/web/`,
  `tapi/` = `src/test/java/com/mangateca/api/`. Las demás rutas son completas desde la raíz.

---

## Phase 1: Setup

**Purpose**: configuración por entorno que el resto de fases da por hecha. No cambia el
comportamiento de ningún test existente.

- [X] T001 [CONFIG] **Modifica** la configuración por entorno:
  - `src/main/resources/application.yaml`: `server.forward-headers-strategy: none` (con comentario:
    `native` + `server.tomcat.remoteip.internal-proxies` solo detrás de un proxy de confianza, R4);
    `springdoc.api-docs.enabled: false` y `springdoc.swagger-ui.enabled: false` (junto a las claves
    `springdoc` existentes); `mangateca.rate-limit.auth-requests-per-minute: 10` y
    `mangateca.rate-limit.general-requests-per-minute: 120`.
  - `src/main/resources/application-dev.yaml`: `springdoc.api-docs.enabled: true` y
    `springdoc.swagger-ui.enabled: true`.
  - `src/test/resources/application-test.yaml`: `springdoc.api-docs.enabled: true`,
    `springdoc.swagger-ui.enabled: true` y ambas cuotas a `100000` (comentario: el contexto se
    comparte y MockMvc sale de `127.0.0.1`, R12).

  `./mvnw verify` sigue en verde (`OpenApiContractIT` usa el perfil `test`). — 
  `src/main/resources/application.yaml`, `src/main/resources/application-dev.yaml`,
  `src/test/resources/application-test.yaml` — FR-002, FR-004, FR-011, FR-011a; research R4, R7, R12

---

## Phase 2: Foundational (bloquea US1 y US2)

**Purpose**: núcleo del límite de peticiones, puro Java y probado sin Spring. Al cerrar la fase nada
está cableado todavía: ninguna respuesta cambia.

**⚠️ CRITICAL**: US1 y US2 no empiezan antes de cerrar esta fase; US3 tampoco puede
cerrarse sin ella (T021 depende de T010). US4 y US5 no dependen de ella.

### Tests (test-first)

- [X] T002 [P] [TEST] Crear `RateLimitPropertiesTests` (sin Spring): `new RateLimitProperties(0, 120)`
  y `(-1, 120)` lanzan `IllegalArgumentException` cuyo mensaje contiene
  `mangateca.rate-limit.auth-requests-per-minute`; `(10, 0)` lo mismo con
  `mangateca.rate-limit.general-requests-per-minute`; `(1, 1)` es válido. Debe no compilar hasta T006.
  — `tsec/RateLimitPropertiesTests.java` — FR-002; data-model «RateLimitProperties»; Constitución II
- [X] T003 [P] [TEST] Crear `QuotaTests` (sin Spring, `MockHttpServletRequest` con `servletPath`):
  (1) `POST` a `/api/v1/auth/register`, `/api/v1/auth/login`, `/api/v1/auth/refresh` y
  `/api/v1/auth/logout` → `AUTH`; (2) `GET /api/v1/auth/me`, `GET /api/v1/auth/login`,
  `GET /api/v1/products`, `POST /api/v1/carts/me/items` y `GET /no-existe` → `GENERAL`;
  (3) exentas (devuelve `null`): `GET /actuator/health`, `GET /actuator/health/readiness`,
  `GET /actuator/info`, y `OPTIONS /api/v1/products` con `Origin` y `Access-Control-Request-Method`;
  (4) `OPTIONS /api/v1/products` sin esas cabeceras → `GENERAL`; (5) `AUTH.tag()` = `auth`,
  `GENERAL.tag()` = `general`; (6) `ClientKey` lanza `NullPointerException` con cuota o cliente nulos
  e `IllegalArgumentException` con cliente en blanco. Debe no compilar hasta T005–T006. —
  `tsec/QuotaTests.java` — FR-001, FR-007; data-model «Quota», «ClientKey»
- [X] T004 [TEST] Crear `RateLimiterTests` (sin Spring; `MutableClock` propio del test que extiende
  `java.time.Clock` con `advance(Duration)`; `SimpleMeterRegistry`), cuota 3 salvo que se indique:
  1. 3 `tryAcquire` del mismo `ClientKey` → `Allowed`; el 4.º → `Rejected` con
     `retryAfterSeconds` = 60 si no avanzó el reloj.
  2. Ventana deslizante (caso borde «cambio de minuto»): 3 atendidas en t = 59 s; en t = 61 s →
     `Rejected` con `retryAfterSeconds` = 58; en t = 119 s → `Allowed`.
  3. `retryAfterSeconds` = `max(1, ceil((oldest + 60 000 − now) / 1000))`: más antigua en t = 0 y
     ahora t = 59 500 ms → 1; ahora t = 30 000 ms → 30; ahora t = 30 001 ms → 30.
  4. SC-001 y US1-2: 1.000 intentos en el mismo segundo → exactamente 3 `Allowed`; los rechazos no
     alargan el bloqueo: tras avanzar 60 s desde la primera atendida → `Allowed`.
  5. FR-008a: el primer `Rejected` tras una atendida tiene `firstRejection = true`; los siguientes
     `false`; tras volver a ser atendido, el siguiente rechazo vuelve a ser `true`.
  6. US1-3 / US1-4: agotar `ClientKey(AUTH, "ip:a")` no afecta a `ClientKey(AUTH, "ip:b")` ni a
     `ClientKey(GENERAL, "ip:a")`; cada cuota usa su propio límite (`auth` 3, `general` 5).
  7. FR-002b: tras 1.000 claves distintas con una petición cada una y avanzar 70 s, una petición más
     (que dispara el barrido) deja `activeWindows()` = 1; una clave con petición hace 30 s no se
     descarta; dos peticiones con menos de 10 s entre sí no recorren el mapa dos veces (se comprueba
     con `activeWindows()` antes/después de avanzar 9 s y 11 s).
  8. FR-008: cada `Rejected` incrementa `mangateca.rate_limit.rejections` con `quota=auth` o
     `quota=general`; el contador no tiene otra etiqueta; sin `MeterRegistry` (`null`) funciona igual.
  9. Concurrencia: 8 hilos × 100 `tryAcquire` de la misma clave con el reloj fijo → exactamente
     3 `Allowed` (cuota 3) y 797 `Rejected`.

  Debe no compilar hasta T007. — `tsec/RateLimiterTests.java` — FR-001, FR-002b, FR-005, FR-008,
  FR-008a; SC-001; research R1, R2, R5

### Implementación

- [X] T005 [P] [CODE] Crear `enum Quota { AUTH, GENERAL }` con `String tag()` (`auth` | `general`) y
  `static @Nullable Quota classify(HttpServletRequest request)`: `null` si
  `CorsUtils.isPreFlightRequest(request)` o si `request.getServletPath()` es `/actuator` o empieza
  por `/actuator/`; `AUTH` si el método es `POST` y la ruta es exactamente una de las cuatro de
  autenticación; `GENERAL` en otro caso. — `sec/Quota.java` — FR-001, FR-007; data-model «Quota»
- [X] T006 [P] [CODE] Crear:
  - `record ClientKey(Quota quota, String client)` con constructor compacto según T003 (6) y
    fábricas `static ClientKey address(Quota quota, String remoteAddr)` (`"ip:" + remoteAddr`) y
    `static ClientKey account(String subject)` (`GENERAL`, `"user:" + subject`); `toString()` que no
    incluya `client`.
  - `sealed interface RateLimitDecision permits Allowed, Rejected` con
    `record Allowed()` (constante `RateLimitDecision.ALLOWED`) y
    `record Rejected(long retryAfterSeconds, boolean firstRejection)` (`retryAfterSeconds ≥ 1`, si no
    `IllegalArgumentException`).
  - `public record RateLimitProperties(@DefaultValue("10") int authRequestsPerMinute,
    @DefaultValue("120") int generalRequestsPerMinute)` con `@ConfigurationProperties("mangateca.rate-limit")`,
    constructor compacto según T002 e `int limitFor(Quota quota)`.

  — `sec/ClientKey.java`, `sec/RateLimitDecision.java`, `sec/RateLimitProperties.java` — FR-002,
  FR-003; data-model; Constitución II, III
- [X] T007 [CODE] Crear `final class RateLimiter` (no `@Component`):
  constructor `(RateLimitProperties properties, Clock clock, @Nullable MeterRegistry registry)`;
  `RateLimitDecision tryAcquire(ClientKey key)`; `int activeWindows()` (visibilidad de paquete, para
  tests). Estado `ConcurrentHashMap<ClientKey, ClientWindow>`; toda lectura y escritura de una
  ventana dentro de `compute(key, …)`. `ClientWindow` clase interna mutable con los campos y reglas
  de data-model («ClientWindow»): búfer circular `long[]` que empieza con capacidad
  `min(limit, 8)` y se duplica hasta `limit`; `lastSeenMs = now` siempre; `rejecting`. Barrido
  amortizado: `AtomicLong lastSweepMs`; si `now − lastSweep ≥ 10 000` y gana el `compareAndSet`,
  recorre las claves y elimina con `computeIfPresent(k, (k, w) -> now − w.lastSeenMs ≥ 60 000 ? null : w)`.
  Contadores `Counter` por cuota creados en el constructor (`mangateca.rate_limit.rejections`,
  `quota`) si hay registro. Javadoc: por instancia (FR-002a), memoria proporcional a clientes activos
  (FR-002b). — `sec/RateLimiter.java` — FR-001, FR-002a, FR-002b, FR-005, FR-008; research R1, R2;
  depende de T005, T006

**Checkpoint**: `./mvnw verify` en verde; T002–T004 pasan; ninguna respuesta HTTP cambia.

---

## Phase 3: User Story 1 - Frenar el abuso de los endpoints de autenticación (Priority: P1) 🎯 MVP

**Goal**: la cuota `AUTH` (por dirección) rechaza con 429 antes de evaluar credenciales.

**Independent Test**: desde una dirección, más inicios de sesión que la cuota → 429 con
`Retry-After`; otra dirección inicia sesión en el mismo minuto.

- [X] T008 [US1] [TEST] Crear `RateLimitIT` (ver «IT del límite»; `@TestPropertySource(properties =
  {"mangateca.rate-limit.auth-requests-per-minute=3", "mangateca.rate-limit.general-requests-per-minute=5",
  "mangateca.cors.allowed-origins=http://localhost:5173"})`; `@ExtendWith(OutputCaptureExtension.class)`)
  con `@Nested class AuthQuota`. Las rutas de autenticación las atiende la cadena de identity
  (`@Order(1)`): estos tests prueban que el filtro llega a ella. Cada test registra su cuenta desde una
  dirección propia de preparación:
  1. **US1-1 / FR-005**: desde A, 3 `POST /api/v1/auth/login` con contraseña errónea → 401; el 4.º →
     429, `Content-Type: application/problem+json`, `Retry-After` entero entre 1 y 60, cuerpo con
     `type` `about:blank`, `title` `Too Many Requests`, `detail`
     `Demasiadas peticiones. Vuelva a intentarlo más tarde.`, `instance` `/api/v1/auth/login` y
     `requestId` igual a la cabecera `X-Request-Id`.
  2. **FR-006 / SC-001**: tras (1), 10 inicios de sesión más desde A con contraseña errónea → todos
     429; después, desde B con la contraseña correcta → 200 (la cuenta no está bloqueada: solo
     cuentan los 3 fallos evaluados, por debajo de los 5 del bloqueo).
  3. **US1-3**: con A agotada, `POST /api/v1/auth/login` desde B → 200.
  4. **US1-4**: con A agotada en `AUTH`, `GET /api/v1/products` desde A → 200.
  5. **FR-001 cuota compartida**: desde C, un `register`, un `login` y un `refresh` (cuerpo inválido)
     → no 429; el 4.º, un `logout` → 429.
  6. **FR-003**: desde D, 3 `POST /api/v1/auth/logout` con tokens válidos de **dos** cuentas
     distintas y el 4.º con una tercera → 429 (la cuota `AUTH` es por dirección aunque haya token).
  7. **FR-005 no ejecuta**: desde E agotada, `POST /api/v1/auth/register` con un correo nuevo → 429;
     después, `POST /api/v1/auth/login` desde F con ese correo → 401 (la cuenta no se creó).
  8. **FR-008a**: tras 3 rechazos consecutivos de A, la salida capturada contiene exactamente **una**
     línea del logger `com.mangateca.api.ratelimit` con `auth` y `/api/v1/auth/login`; ninguna línea
     de ese logger contiene la dirección de A ni el correo de la cuenta.
  9. **Caso borde «bloqueo de cuenta y límite a la vez»**: bloquear la cuenta W con 5 contraseñas
     erróneas repartidas entre dos direcciones (3 + 2); leer con `JdbcTemplate`
     `failed_login_attempts` y `locked_until` de `users` para W; desde una tercera dirección, agotar la
     cuota con 3 inicios de sesión de un correo inexistente y enviar 5 más contra W → todos 429;
     `failed_login_attempts` y `locked_until` de W no cambian.

  US1-2 (pasa el tiempo de espera) se prueba con reloj controlado en T004 (2) y (4). Debe fallar
  hasta T010. — `tsec/RateLimitIT.java` — US1-1, US1-3, US1-4; FR-001, FR-003, FR-005, FR-006,
  FR-008a; SC-001; caso borde «bloqueo de cuenta y límite a la vez»
- [X] T009 [US1] [CODE] Crear `final class RateLimitFilter extends OncePerRequestFilter` (no bean):
  constructor `(RateLimiter limiter, ProblemDetailsResponseWriter writer)`; `shouldNotFilter` →
  `Quota.classify(request) == null`; clave: `AUTH` → `ClientKey.address(AUTH, request.getRemoteAddr())`;
  `GENERAL` → `ClientKey.account(jwt.getName())` si
  `SecurityContextHolder.getContext().getAuthentication()` es `JwtAuthenticationToken`, si no
  `ClientKey.address(GENERAL, request.getRemoteAddr())`. `Allowed` → `chain.doFilter`. `Rejected` →
  método `static void reject(HttpServletRequest, HttpServletResponse, ProblemDetailsResponseWriter,
  Quota, RateLimitDecision.Rejected)` de visibilidad de paquete (lo reutiliza T015): fija
  `Retry-After`, escribe el 429 con `writer.write(request, response, HttpStatus.TOO_MANY_REQUESTS,
  "Demasiadas peticiones. Vuelva a intentarlo más tarde.")` y, solo si `firstRejection`, registra con
  `LoggerFactory.getLogger("com.mangateca.api.ratelimit").atInfo().addKeyValue("rate_limit.quota",
  quota.tag()).addKeyValue("url.path", request.getRequestURI()).log("Cuota de peticiones agotada")`.
  No llama a la cadena. Javadoc: no autentica, solo lee la autenticación resuelta (Constitución V). —
  `sec/RateLimitFilter.java` — FR-003, FR-005, FR-006, FR-008a; research R3, R5; depende de T007
- [X] T010 [US1] [CODE] **Modifica (002)** `SecurityConfiguration`:
  `@EnableConfigurationProperties({CorsProperties.class, RateLimitProperties.class})`; nuevo
  `@Bean RateLimiter rateLimiter(RateLimitProperties, ObjectProvider<Clock>, ObjectProvider<MeterRegistry>)`
  con `getIfAvailable(Clock::systemUTC)` y `getIfAvailable()`; nuevo
  `@Bean Customizer<HttpSecurity> httpSecurityHardening(RateLimiter limiter, ProblemDetailsResponseWriter writer)`
  (tipo de retorno exactamente `Customizer<HttpSecurity>`) que devuelve
  `http -> http.addFilterAfter(new RateLimitFilter(limiter, writer), BearerTokenAuthenticationFilter.class)`.
  Spring Security lo aplica a las **cinco** cadenas; no se toca ninguna otra configuración de
  seguridad. El filtro no es bean: no se registra en el servlet. **Verificar** que `addFilterAfter`
  acepta `BearerTokenAuthenticationFilter` en las cadenas que no lo contienen (identity, catalog,
  inventory, métricas); si falla al arrancar, usar `addFilterBefore(..., AuthorizationFilter.class)`
  y anotarlo en «Notas de implementación». Los slices `@WebMvcTest` que importan
  `SecurityConfiguration` siguen arrancando. Ver «Notas de cableado» del plan. — `sec/SecurityConfiguration.java`
  — FR-001, FR-002, FR-006; research R3; depende de T009

**Checkpoint**: T008 en verde; `./mvnw verify` en verde (FR-022: ningún test existente cambia).

---

## Phase 4: User Story 2 - Proteger toda la API frente a inundaciones de peticiones (Priority: P1)

**Goal**: la cuota `GENERAL` (por cuenta o dirección) cubre el resto de la API, con exenciones,
tokens inválidos contados contra la dirección, proxy de confianza, métrica y contrato OpenAPI.

**Independent Test**: superar la cuota general contra el catálogo desde una dirección → 429; las
sondas y el preflight siguen respondiendo.

**Depende de** US1 (T009–T010: el filtro ya aplica ambas cuotas).

- [X] T011 [US2] [TEST] **Modifica** `RateLimitIT` (T008): `@Nested class GeneralQuota`:
  1. **US2-1**: desde G, 5 `GET /api/v1/products` → 200; el 6.º → 429 con `Retry-After`.
  2. **US2-2 / FR-003**: desde H con el token de la cuenta X, 5 `GET /api/v1/users/me` → 200 y el
     6.º → 429; desde H con el token de la cuenta Y → 200; desde H sin token,
     `GET /api/v1/products` → 200 (la cuota de la cuenta y la de la dirección son distintas).
  3. **US2-3 / FR-007**: con G agotada, `GET /actuator/health/readiness`, `/actuator/health/liveness`
     y `/actuator/info` desde G → 200; y 10 `GET /actuator/prometheus` desde G con la credencial del
     recolector (`mangateca.observability.metrics.password` añadido al `@TestPropertySource`, HTTP
     Basic con usuario `metrics`) → 200 todas.
  4. **US2-4 / FR-007**: desde I, 10 `OPTIONS /api/v1/products` con `Origin: http://localhost:5173`
     y `Access-Control-Request-Method: GET` → 200; después 5 `GET /api/v1/products` desde I → 200.
  5. **Caso borde token inválido**: desde J, 5 `GET /api/v1/users/me` con
     `Authorization: Bearer invalido` → 401; el 6.º → 429; después `GET /api/v1/products` sin token
     desde J → 429 (misma cuota de la dirección).
  6. **Una sola cuenta por petición**: desde K, 5 `GET /api/v1/users/me` sin token → 401; el 6.º →
     429 (si se contara dos veces, el 3.º ya sería 429).
  7. **FR-008**: tras los rechazos anteriores, el `MeterRegistry` del contexto tiene
     `mangateca.rate_limit.rejections` con `quota=general` y `quota=auth` mayores que 0, y las claves
     de etiqueta de esos contadores, salvo las comunes del registro, son solo `quota`.
  8. **FR-003 rutas anónimas**: desde L, 5 `GET /api/v1/products` con el token de la cuenta X → 200;
     el 6.º con el token de la cuenta Y → 429, y `GET /api/v1/stock-availabilities` sin token desde L
     → 429 (catálogo e inventario cuentan por dirección aunque haya token; misma cuota `GENERAL`).

  Debe fallar en (5) hasta T015. — `tsec/RateLimitIT.java` — US2-1 … US2-4; FR-003, FR-007, FR-008;
  SC-002; casos borde «token inválido o caducado» y «varias cadenas de seguridad»
- [X] T012 [P] [US2] [TEST] Crear dos IT con Tomcat real (ver «IT del proxy»),
  `mangateca.rate-limit.general-requests-per-minute=3`:
  - `UntrustedForwardedHeadersIT` (configuración por defecto, `forward-headers-strategy: none`):
    4 `GET /api/v1/products`, cada uno con un `X-Forwarded-For` distinto → el 4.º es 429 (la cabecera
    se ignora).
  - `TrustedProxyIT` (`server.forward-headers-strategy=native`,
    `server.tomcat.remoteip.internal-proxies=127\\.0\\.0\\.1`): 3 con `X-Forwarded-For: 203.0.113.1`
    → 200 y el 4.º → 429; con `X-Forwarded-For: 203.0.113.2` → 200.

  Pasa en cuanto existe T010 (el comportamiento es de Tomcat; el test fija el contrato). —
  `tsec/UntrustedForwardedHeadersIT.java`, `tsec/TrustedProxyIT.java` — FR-004; caso borde «cliente
  detrás de un proxy»; research R4
- [X] T013 [P] [US2] [TEST] **Modifica (016)** `OpenApiContractIT.audit(...)`: cada operación bajo
  `/api/v1` declara la respuesta `429` con contenido `application/problem+json` y la cabecera
  `Retry-After` (`integer`, `minimum: 1`); `PUT /api/v1/users/me/password` conserva su descripción
  actual del 429. Debe fallar hasta T016. — `tweb/OpenApiContractIT.java` — FR-023
- [X] T014 [US2] [CODE] Crear `final class RateLimitedAuthenticationEntryPoint implements
  AuthenticationEntryPoint` (decorador, no bean): constructor `(AuthenticationEntryPoint delegate,
  RateLimiter limiter, ProblemDetailsResponseWriter writer)`; en `commence`: `Quota q =
  Quota.classify(request)`; si es `null` → delegar; si no, `limiter.tryAcquire(ClientKey.address(q,
  request.getRemoteAddr()))`: `Rejected` → `RateLimitFilter.reject(...)` (no duplicar la escritura
  del 429 ni el log); `Allowed` → delegar (401 actual). — `sec/RateLimitedAuthenticationEntryPoint.java`
  — caso borde «token inválido»; research R3; depende de T009
- [X] T015 [US2] [CODE] **Modifica** `SecurityConfiguration.securityFilterChain`: solo
  `oauth2ResourceServer(...).authenticationEntryPoint(new RateLimitedAuthenticationEntryPoint(entryPoint,
  limiter, writer))`; `exceptionHandling(...)` conserva `entryPoint` sin cambios. — `sec/SecurityConfiguration.java`
  — research R3; plan «Notas de cableado»; depende de T014
- [X] T016 [US2] [CODE] **Modifica (016)** `OpenApiConfiguration`: nuevo `@Bean OpenApiCustomizer
  rateLimitCustomizer()` que registra en `components.headers` `RetryAfter` (`IntegerSchema` con
  `minimum(1)`, descripción «Segundos hasta que el cliente recupera cuota.») y añade a **toda**
  operación bajo `/api/v1` la respuesta `"429"` (descripción «Demasiadas peticiones.», contenido
  `application/problem+json` con `$ref: #/components/schemas/ProblemDetail`, cabecera `Retry-After`
  por referencia) **solo si no la declara ya**. Garantizar que el 429 nuevo también lleva
  `X-Request-Id`: anotar ambos customizers con `@Order` para que `rateLimitCustomizer` corra antes de
  `requestIdCustomizer`. Regenerar el contrato con
  `./mvnw test -Dtest=OpenApiContractIT -Dmangateca.openapi.update=true` y revisar el diff de
  `docs/api/openapi.json` (solo 429 añadidos). — `web/OpenApiConfiguration.java`, `docs/api/openapi.json`
  — FR-023; Constitución IV; depende de T013

**Checkpoint**: T011–T013 en verde; `./mvnw verify` en verde.

---

## Phase 5: User Story 3 - Endurecer las respuestas del navegador (Priority: P2)

**Goal**: cabeceras de FR-010 en toda respuesta de las cinco cadenas; CSP propia de la documentación en
`dev`/`test`; documentación apagada en producción; HSTS en peticiones seguras.

**Independent Test**: inspeccionar las cabeceras de una respuesta 200 y de errores 401, 403, 404,
405 y 429.

**Depende de** US1 (T010): T021 amplía el bean `httpSecurityHardening` que crea T010 (y que
necesita el `RateLimiter` de la fase 2), y el caso 429 de T017 lo produce ese filtro. T019 amplía
los IT de T012 (US2). T017, T018 y T020 pueden escribirse antes.

- [X] T017 [US3] [TEST] Crear `SecurityHeadersIT` (ver «IT del límite»; `@TestPropertySource` con
  `mangateca.rate-limit.general-requests-per-minute=2` y `mangateca.cors.allowed-origins=http://localhost:5173`).
  Un método de aserción común comprueba los valores **exactos** de contracts/http-hardening.md §2:
  `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`,
  `Content-Security-Policy: default-src 'none'; frame-ancestors 'none'`,
  `Permissions-Policy: camera=(), microphone=(), geolocation=()`,
  `Cache-Control: no-cache, no-store, max-age=0, must-revalidate`, `Pragma: no-cache`, `Expires: 0`,
  y la ausencia de `Strict-Transport-Security` en peticiones no seguras. Casos:
  1. **US3-1**, una respuesta de cada una de las cinco cadenas y cada tipo de error:
     - catálogo (`@Order(2)`): 200 `GET /api/v1/products`; 429 al tercer `GET /api/v1/products`
       desde la misma dirección;
     - disponibilidad de stock (`@Order(3)`): `GET /api/v1/stock-availabilities` (se comprueban las
       cabeceras, sea cual sea el código);
     - autenticación (`@Order(1)`): 401 `POST /api/v1/auth/login` con contraseña errónea;
     - principal: 401 `GET /api/v1/users/me` sin token; 403 `GET /api/v1/admin/products` con token
       `CUSTOMER`; 403 CORS con `Origin: https://evil.example`; 404 `GET /api/v1/no-existe` con token
       válido; 405 `DELETE /api/v1/auth/login` **con token válido** (sin token la cadena principal
       responde 401, porque `DELETE` no entra en la cadena de identity); 200 `GET /actuator/health`;
     - métricas (`@Order(0)`): 401 `GET /actuator/prometheus` sin credencial.
  2. **US3-2 / FR-012**: `GET /api/v1/products` con `secure(true)` →
     `Strict-Transport-Security: max-age=31536000 ; includeSubDomains`.
  3. **US3-3 / FR-011**: `GET /v3/api-docs` y `GET /swagger-ui/index.html` → 200 con
     `Content-Security-Policy: default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'self'; font-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'`
     y el resto de cabeceras iguales.

  Debe fallar hasta T020–T021. — `tsec/SecurityHeadersIT.java` — US3-1, US3-2, US3-3; FR-009, FR-010,
  FR-011, FR-012; SC-003; casos borde «error antes de llegar a un controlador» y «varias cadenas de
  seguridad»
- [X] T018 [P] [US3] [TEST] Crear `ApiDocsProductionIT`:
  1. **US3-4 / FR-011a**: `@SpringBootTest(properties = {"springdoc.api-docs.enabled=false",
     "springdoc.swagger-ui.enabled=false"})` + MockMvc: `GET /v3/api-docs`,
     `GET /v3/api-docs/swagger-config`, `GET /swagger-ui.html` y `GET /swagger-ui/index.html` sin token
     → 404 con `Content-Type: application/problem+json` (no 401: las rutas siguen en `permitAll`).
  2. **FR-012a** (los valores que no puede probar un contexto con perfil `test`): con
     `YamlPropertySourceLoader`, `application.yaml` declara `springdoc.api-docs.enabled=false`,
     `springdoc.swagger-ui.enabled=false` y `server.forward-headers-strategy=none`;
     `application-dev.yaml` declara ambas claves de springdoc a `true`.

  Pasa en cuanto existe T001; fija el contrato. — `tweb/ApiDocsProductionIT.java` — US3-4; FR-011a,
  FR-012a; research R7
- [X] T019 [P] [US3] [TEST] **Modifica** `TrustedProxyIT` y `UntrustedForwardedHeadersIT` (T012):
  con `X-Forwarded-Proto: https`, el proxy de confianza produce
  `Strict-Transport-Security: max-age=31536000 ; includeSubDomains`; sin proxy de confianza la
  respuesta **no** lleva HSTS. Puede pasar antes de T021 (los valores por defecto de Spring Security
  coinciden); fija el contrato para que T020 no lo cambie. — `tsec/TrustedProxyIT.java`,
  `tsec/UntrustedForwardedHeadersIT.java` — FR-012; research R4, R6; depende de T012
- [X] T020 [US3] [CODE] Crear `final class SecurityHeaders implements
  Customizer<HeadersConfigurer<HttpSecurity>>` (no bean; constante `DOCS_CSP` y `API_CSP` con los
  valores exactos de T017): `contentTypeOptions` y `cacheControl` por defecto;
  `frameOptions(FrameOptionsConfig::deny)`; `referrerPolicy(r -> r.policy(ReferrerPolicy.NO_REFERRER))`;
  `httpStrictTransportSecurity(h -> h.maxAgeInSeconds(31_536_000).includeSubDomains(true))`;
  `permissionsPolicyHeader(p -> p.policy("camera=(), microphone=(), geolocation=()"))` (nunca el
  deprecado `permissionsPolicy`); CSP con dos `addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(...,
  new StaticHeadersWriter("Content-Security-Policy", ...)))`: `DOCS_CSP` para
  `/swagger-ui.html`, `/swagger-ui/**`, `/v3/api-docs`, `/v3/api-docs/**`
  (`PathPatternRequestMatcher`, `OrRequestMatcher`) y `API_CSP` para su negación
  (`NegatedRequestMatcher`). — `sec/SecurityHeaders.java` — FR-009, FR-010, FR-011, FR-012;
  research R6, R7
- [X] T021 [US3] [CODE] **Modifica** el bean `httpSecurityHardening` de T010 en
  `SecurityConfiguration`: además del filtro, `http.headers(new SecurityHeaders())`. Así las cinco
  cadenas llevan las cabeceras; `MetricsSecurityConfiguration` y las cadenas de identity, catalog e
  inventory no se tocan. — `sec/SecurityConfiguration.java` — FR-009; research R6; depende de T010,
  T020

**Checkpoint**: T017–T019 en verde; `./mvnw verify` en verde.

---

## Phase 6: User Story 4 - Desplegar en producción con CORS seguro (Priority: P2)

**Goal**: sin perfil `dev` ni `test`, la aplicación no arranca sin orígenes o con un origen `http`.

**Independent Test**: arrancar sin perfiles con orígenes vacíos y con `http://`; ambos fallan con un
mensaje que nombra la propiedad o el origen.

Independiente de US1–US3 (solo comparte `SecurityConfiguration.java`: aplicar después de T010, T015
y T021 si se trabaja en paralelo).

- [X] T022 [P] [US4] [TEST] **Modifica (002)** `CorsPropertiesTests`: `requireProductionOrigins()`
  1. lista vacía → `IllegalStateException` con mensaje exacto
     `La propiedad mangateca.cors.allowed-origins está vacía: producción exige al menos un origen https (MANGATECA_CORS_ALLOWED_ORIGINS).`;
  2. `[https://tienda.mangateca.com, http://x.example]` → mensaje exacto
     `Origen no permitido en producción en mangateca.cors.allowed-origins: 'http://x.example'. Producción solo admite orígenes https.`;
  3. `[https://tienda.mangateca.com]` y `[HTTPS://Tienda.Mangateca.com]` → sin excepción;
  4. la validación de formato existente no cambia (`*`, barra final y ruta siguen fallando en el
     constructor).

  Debe no compilar hasta T024. — `tsec/CorsPropertiesTests.java` — FR-013, FR-014, FR-015; caso borde
  «mayúsculas o barra final»
- [X] T023 [P] [US4] [TEST] Crear `ProductionCorsStartupTests` (sin contexto de Spring): invoca
  `new SecurityConfiguration().corsFilter(new CorsProperties(origins), writer, environment)` con un
  `ProblemDetailsResponseWriter` real (`JsonMapper.builder().build()`) y un `MockEnvironment`. Una
  excepción de este método de `@Bean` es la que impide arrancar la aplicación (plan, «Testing»):
  1. **US4-1 / US4-5**: `MockEnvironment` sin perfiles activos y lista vacía → `IllegalStateException`
     con el mensaje de T022 (1).
  2. **US4-2**: sin perfiles y `[http://tienda.mangateca.com]` → mensaje de T022 (2) con ese origen.
  3. **US4-3**: sin perfiles y `[https://tienda.mangateca.com]` → devuelve el filtro; al ejecutarlo
     con `MockHttpServletRequest` `GET /api/v1/products` y `Origin: https://tienda.mangateca.com`
     escribe `Access-Control-Allow-Origin: https://tienda.mangateca.com` y
     `Access-Control-Allow-Credentials: true`; con `Origin: https://evil.example` → 403
     `application/problem+json`.
  4. **US4-4 / FR-015**: perfil `dev` (`setActiveProfiles("dev")`) y `[http://localhost:5173]` → sin
     excepción; perfil `test` y lista vacía → sin excepción.
  5. **FR-012a**: perfil `staging` y lista vacía → falla como (1).

  Debe no compilar hasta T025 (el método aún no recibe `Environment`). —
  `tsec/ProductionCorsStartupTests.java` — US4-1 … US4-5; FR-012a, FR-013, FR-014, FR-015, FR-016;
  SC-005
- [X] T024 [US4] [CODE] **Modifica (002)** `CorsProperties`: método público `void requireProductionOrigins()`
  que lanza `IllegalStateException` con los mensajes exactos de T022 (1) y (2) (primer origen cuyo
  esquema, en minúsculas con `Locale.ROOT`, no es `https`). Constructor y validación de formato sin
  cambios. — `sec/CorsProperties.java` — FR-013, FR-014, FR-015; research R8
- [X] T025 [US4] [CODE] **Modifica** `SecurityConfiguration.corsFilter`: nuevo parámetro
  `Environment environment`; si `!environment.matchesProfiles("dev | test")` →
  `properties.requireProductionOrigins()` antes de construir el filtro. Resto del `CorsFilter` sin
  cambios (FR-016). — `sec/SecurityConfiguration.java` — FR-012a, FR-013, FR-014, FR-016; research R8;
  depende de T024

**Checkpoint**: T022–T023 en verde; `CorsIT` sin cambios y en verde; `./mvnw verify` en verde.

---

## Phase 7: User Story 5 - Detectar dependencias vulnerables antes de producción (Priority: P3)

**Goal**: escaneo de dependencias con Dependency-Check en local y en GitHub Actions, con hallazgos
aceptados que caducan.

**Independent Test**: añadir temporalmente `org.apache.commons:commons-text:1.9` y ejecutar el
escaneo: falla nombrando `commons-text`, `1.9` y `CVE-2022-42889`.

Independiente de US1–US4.

- [X] T026 [US5] [DOC] Crear `ADR-008-dependency-scanning.md` con el formato de
  `docs/adr/ADR-007-observability.md`: contexto (sin escaneo ni CI), decisión
  (`org.owasp:dependency-check-maven` 13.0.0, solo build, `failBuildOnCVSS=7`, supresiones con
  `until`), alternativas de research R9 (OSV-Scanner, Trivy, Dependabot) con su motivo de descarte,
  consecuencias (descarga inicial de NVD, `NVD_API_KEY` opcional y nunca versionada, licencia
  Apache-2.0, compatible con Java 25, no forma parte de `./mvnw verify`). Antes de T029
  (Constitución III). — `docs/adr/ADR-008-dependency-scanning.md` — FR-017; Constitución III
- [X] T027 [P] [US5] [TEST] Crear `DependencyCheckSuppressionsTests` (sin Spring; parser DOM del JDK
  con `setNamespaceAware(true)`; validador `static List<String> violations(Document doc)` dentro del
  test):
  1. el fichero real `config/dependency-check-suppressions.xml` existe, es XML válido y
     `violations` está vacío;
  2. fixtures en texto: entrada válida (`until="2027-02-01Z"`, `Aceptado: 2026-11-12`,
     `Justificación: x`, `packageUrl`, `vulnerabilityName`) → sin violaciones; `until` a 91 días de la
     aceptación → violación; sin `until` → violación; `until` sin `Z` o con otro formato → violación;
     sin `Aceptado:` → violación; `Justificación:` vacía → violación; sin `vulnerabilityName` ni `cve`
     → violación; sin `packageUrl` → violación; raíz sin entradas → sin violaciones.

  El test no depende de la fecha actual (la caducidad la aplica Dependency-Check). Debe fallar hasta
  T028. — `tapi/build/DependencyCheckSuppressionsTests.java` — FR-019, FR-019a; research R10
- [X] T028 [P] [US5] [CONFIG] Crear `config/dependency-check-suppressions.xml`: raíz
  `<suppressions xmlns="https://jeremylong.github.io/DependencyCheck/dependency-suppression.1.3.xsd">`
  sin entradas y un comentario XML con la plantilla de data-model («Hallazgo aceptado»). —
  `config/dependency-check-suppressions.xml` — FR-019
- [X] T029 [US5] [CONFIG] **Modifica** `pom.xml`: propiedad `dependency-check-maven.version` = `13.0.0`
  y plugin `org.owasp:dependency-check-maven` en `<build><plugins>` **sin** `<executions>` (no corre
  en `./mvnw verify`), con `<failBuildOnCVSS>7</failBuildOnCVSS>`,
  `<suppressionFiles><suppressionFile>${project.basedir}/config/dependency-check-suppressions.xml</suppressionFile></suppressionFiles>`,
  `<formats><format>HTML</format><format>JSON</format></formats>`,
  `<ossindexAnalyzerEnabled>false</ossindexAnalyzerEnabled>`,
  `<assemblyAnalyzerEnabled>false</assemblyAnalyzerEnabled>`. La clave de NVD **no** se configura en
  el `pom.xml`: llega por `-DnvdApiKey`. — `pom.xml` — FR-017, FR-018, FR-020, FR-021b; research R9;
  depende de T026, T028
- [X] T030 [US5] [DOC] Ejecutar `./mvnw -B dependency-check:check ${NVD_API_KEY:+-DnvdApiKey="$NVD_API_KEY"}` con las
  dependencias actuales. Por cada hallazgo con CVSS ≥ 7.0: subir la versión si hay una corregida
  compatible (gestionada por el BOM de Spring Boot cuando aplique) o, si no es explotable en
  Mangateca, registrarlo en `config/dependency-check-suppressions.xml` con justificación y `until` ≤
  90 días. Anotar el resultado (hallazgos, decisiones, duración) en «Notas de implementación». —
  `config/dependency-check-suppressions.xml`, `pom.xml` (solo si se sube una versión) — US5-1,
  US5-4; FR-018, FR-020; depende de T029
- [X] T031 [US5] [CI] Crear `.github/workflows/dependency-scan.yml` según
  contracts/dependency-scan.md §3: `name: dependency-scan`; disparadores `pull_request`
  (`branches: [main]`), `push` (`branches: [main]`), `schedule` (`cron: '0 6 * * 1'`) y
  `workflow_dispatch`; `permissions: contents: read`; un trabajo con id y nombre `dependency-scan`
  en `ubuntu-latest` con `timeout-minutes: 60`: `actions/checkout`, `actions/setup-java`
  (`distribution: temurin`, `java-version: '25'`, `cache: maven`), `actions/cache` de
  `~/.m2/repository/org/owasp/dependency-check-data` (clave con `github.run_id` y `restore-keys` por
  prefijo, para guardar siempre la base actualizada), paso
  `./mvnw -B dependency-check:check ${NVD_API_KEY:+-DnvdApiKey="$NVD_API_KEY"}` con
  `env: NVD_API_KEY: ${{ secrets.NVD_API_KEY }}`, y `actions/upload-artifact` con `if: always()`,
  `name: dependency-check-report`, `path: target/dependency-check-report.*`. **Toda acción fijada por
  SHA completo** con la versión en comentario; obtener los SHA en el momento con
  `gh api repos/<owner>/<action>/git/ref/tags/<tag>` (y resolver el tag anotado si hace falta),
  **nunca** inventarlos. — `.github/workflows/dependency-scan.yml` — US5-5, US5-6; FR-021a;
  research R11; depende de T029

**Checkpoint**: T027 en verde; `./mvnw verify` en verde; el escaneo local pasa (o falla solo por
hallazgos registrados en T030).

---

## Phase 8: Polish & Cross-Cutting Concerns

- [X] T032 [DOC] Crear `docs/security.md` con secciones: **Límite de peticiones** (cuotas, rutas de
  cada cuota, clave por cuenta o dirección, exenciones, variables de entorno de
  contracts/http-hardening.md §5, una sola instancia (FR-002a) y pérdida de contadores al reiniciar);
  **Proxy de confianza** (`SERVER_FORWARD_HEADERS_STRATEGY=native` +
  `SERVER_TOMCAT_REMOTEIP_INTERNAL_PROXIES`, y aviso: la lista por defecto de Tomcat confía en todas
  las redes privadas, R4); **Producción por defecto** (perfiles `dev`/`test`, CORS `https`
  obligatorio con sus mensajes, documentación apagada, HSTS); **Cabeceras** (tabla de §2);
  **Observabilidad** (métrica y log de §6); **Escaneo de dependencias** (orden local, `NVD_API_KEY`,
  añadir, renovar y retirar un hallazgo aceptado con el formato y el máximo de 90 días, flujo de CI y
  su artefacto). — `docs/security.md` — FR-002a, FR-021; Higiene operacional
- [X] T033 [P] [DOC] **Modifica (016)** `docs/observability.md`: añadir la métrica
  `mangateca_rate_limit_rejections_total{quota}` y el logger `com.mangateca.api.ratelimit` con enlace
  a `docs/security.md`. **Modifica** `README.md` si lista variables de entorno o documentación del
  proyecto: añadir las de §5 y el enlace a `docs/security.md`. — `docs/observability.md`, `README.md`
  — FR-008, FR-021
- [X] T034 [DOC] Ejecutar [quickstart.md](quickstart.md): §1 (`./mvnw verify` sin advertencias,
  `SeedDataIT` incluido), §2.1–§2.3, §2.4 en navegador (si la consola muestra violaciones de CSP,
  añadir la fuente mínima a `DOCS_CSP`, actualizar T017 y contracts/http-hardening.md §2 y anotarlo en
  research R7), §2.5 (SC-007: ningún 429 con el cliente web sobre la semilla) y §4 con la prueba
  negativa de `commons-text:1.9` (sin commitearla). Marcar tareas y anotar desviaciones en «Notas de
  implementación». — `specs/020-security-hardening/tasks.md` — SC-001–SC-007; CLAUDE.md (semilla
  antes del commit)

---

## Dependencies & Execution Order

### Grafo de dependencias entre fases

```text
Phase 1 Setup (T001)
   ├─▶ Phase 2 Foundational (T002–T007)
   │      └─▶ Phase 3 US1 cuota de autenticación (T008–T010)  🎯 MVP
   │             ├─▶ Phase 4 US2 cuota general (T011–T016)
   │             └─▶ Phase 5 US3 cabeceras y documentación (T017–T021)
   │                    (T021 amplía el bean `httpSecurityHardening` de T010; el 429 de T017 lo
   │                     produce T010; T019 necesita T012 de US2)
   ├─▶ Phase 6 US4 CORS de producción (T022–T025)
   └─▶ Phase 7 US5 escaneo de dependencias (T026–T031)     (no toca código de runtime)
                         └─▶ Phase 8 Polish (T032–T034)    (tras todas las historias)
```

`SecurityConfiguration.java` es el único archivo de runtime compartido (T010, T015, T021, T025):
si se trabaja en paralelo, esas cuatro tareas se aplican en serie.

### Dentro de cada fase

- Phase 2: (T002, T003, T004) → (T005, T006) → T007.
- US1: T008 → T009 → T010.
- US2: (T011, T012, T013) → T014 → T015; T013 → T016.
- US3: (T017, T018, T019) → T020 → T021; T019 depende de T012.
- US4: (T022, T023) → T024 → T025.
- US5: T026 → (T027, T028) → T029 → T030 → T031.
- Polish: T032 → T033; T034 al final.

## Parallel Opportunities (por fase)

- Phase 2: T002, T003 y T004 (archivos de test distintos); después T005 y T006.
- US2: T012 y T013 junto con T011.
- US3: T018 y T019 junto con T017.
- US4: T022 y T023.
- US5: T027 y T028.
- Entre historias: US4 y US5 pueden avanzar en paralelo con US1/US2 salvo las tareas sobre
  `SecurityConfiguration.java`. US3 puede escribir T017, T018 y T020 en paralelo con US2, pero T021
  espera a T010 y T019 a T012. US5 es totalmente independiente.

### Parallel Example: tras Phase 1

```text
Línea A (runtime del límite):  T002–T007 → T008–T010 → T011–T016
Línea B (cabeceras):            T017–T020 → T021 (después de T010/T015 en SecurityConfiguration)
Línea C (escaneo):              T026–T031
```

## Trazabilidad FR → tareas

| FR | Implementación | Test |
|----|----------------|------|
| FR-001 | T005, T007, T009, T010 | T003, T004 (1)(2), T008 (5) |
| FR-002 | T001, T006, T010 | T002 |
| FR-002a | T007, T032 | — (documental) |
| FR-002b | T007 | T004 (7) |
| FR-003 | T006, T009 | T008 (6), T011 (2)(8) |
| FR-004 | T001 (Tomcat nativo) | T012 |
| FR-005 | T007, T009 | T004 (1)(3), T008 (1)(7), T011 (1) |
| FR-006 | T009, T010 (filtro antes de autorizar y del controlador) | T008 (2) |
| FR-007 | T005 | T003 (3)(4), T011 (3)(4) |
| FR-008 | T007 | T004 (8), T011 (7) |
| FR-008a | T007, T009 | T004 (5), T008 (8) |
| FR-009 | T020, T021 | T017 (1) |
| FR-010 | T020 | T017 |
| FR-011 | T001, T020 | T017 (3) |
| FR-011a | T001 | T018 (1) |
| FR-012a | T025 | T018 (2), T023 (1)(5) |
| FR-012 | T020 | T017 (2), T019 |
| FR-013 | T024, T025 | T022 (1), T023 (1) |
| FR-014 | T024, T025 | T022 (2), T023 (2) |
| FR-015 | T024 (sin cambios de formato) | T022 (3)(4), T023 (4) |
| FR-016 | T025 (resto del `CorsFilter` intacto) | T023 (3), `CorsIT` |
| FR-017 | T026, T029 | T030, T034 (§4) |
| FR-018 | T029 | T030, T034 (§4 prueba negativa) |
| FR-019 | T028 | T027 |
| FR-019a | T028 (`until`) | T027, T034 (§4 `until` pasado) |
| FR-020 | T029 (`failBuildOnCVSS=7`) | T030 |
| FR-021 | T032 | — (documental) |
| FR-021a | T031 | T034 (comprobación en el PR) |
| FR-021b | T029 | T030 |
| FR-022 | todas | suite existente en cada checkpoint |
| FR-023 | T016 | T013 |

SC-004 (análisis externo de cabeceras) se cubre con los valores exactos de T017; no requiere tarea
propia. SC-006 se cubre con T030, T031 y la prueba negativa de T034.

## Trazabilidad escenarios → tests

| Escenario | Test |
|-----------|------|
| US1-1 | T008 (1) |
| US1-2 | T004 (2)(4) (reloj controlado) |
| US1-3, US1-4 | T008 (3), (4) |
| US2-1 … US2-4 | T011 (1)–(4) |
| US3-1 … US3-3 | T017 (1)–(3) |
| US3-4 | T018 (1) |
| US4-1 … US4-5 | T023 (1)–(5), T022 |
| US5-1, US5-4 | T030, T034 (§4) |
| US5-2, US5-3 | T034 (§4: `until` futuro pasa, pasado falla), T027 |
| US5-5, US5-6 | T031, T034 (PR y `workflow_dispatch`) |
| Edge Cases: proxy, token inválido, bloqueo y límite, reinicio, muchos clientes, cambio de minuto, 429 desde otro origen, error antes del controlador, orígenes con mayúsculas, varias cadenas de seguridad | T012, T011 (5), T008 (2)(9), T032 (documental), T004 (7), T004 (2), `CorsIT` (expone `Retry-After`, sin cambios), T017 (1), T022 (3)(4), T008 + T011 (8) + T017 (1) |

## Implementation Strategy

### MVP (Setup + Foundational + US1)

Phase 1–3: el inicio de sesión y el registro dejan de aceptar pruebas masivas de credenciales, el
hueco más grave.

### Entrega incremental

1. Setup + Foundational → `./mvnw verify` (nada cambia para los clientes).
2. US1 → cuota de autenticación.
3. US2 → cuota general, tokens inválidos, proxy, métrica y contrato 429.
4. US3 → cabeceras y documentación apagada en producción.
5. US4 → CORS de producción al arrancar.
6. US5 → escaneo local y en CI.
7. Polish → `docs/security.md` y quickstart.

## Notes

- Commits sugeridos (agrupados por fase, Conventional Commits con IDs):
  1. `feat(security): add per-client rate limiting with auth and general quotas (T001–T016)`
  2. `feat(security): add security headers and fail-fast production CORS (T017–T025)`
  3. `ci(security): add dependency scanning with OWASP Dependency-Check (T026–T031)`
  4. `docs(security): document hardening defaults and validate quickstart (T032–T034)`
- El commit 1 cambia la cadena de seguridad principal y el contrato OpenAPI: revisarlo como unidad
  propia. El commit 3 añade un flujo de CI y una dependencia de build (ADR-008).

## Notas de implementación (desviaciones)

- **T005 / T014 (clasificación de rutas)**: `Quota.classify` usa `UrlPathHelper.defaultInstance.getPathWithinApplication(request)`
  en lugar de `getServletPath()`: con MockMvc el `servletPath` va vacío y la ruta llega en `pathInfo`, así que
  todo se clasificaba como `GENERAL`. Con Tomcat real da el mismo resultado y además elimina parámetros de ruta.
- **T010**: `addFilterAfter(..., BearerTokenAuthenticationFilter.class)` funciona en las cinco cadenas (también en
  las que no contienen ese filtro); no hizo falta el respaldo `addFilterBefore(AuthorizationFilter)`.
- **T011**: `RateLimitIT` añade `management.prometheus.metrics.export.enabled=true`; bajo MockMvc el endpoint
  `/actuator/prometheus` no existe sin esa propiedad (404).
- **T012 / T019**: `UntrustedForwardedHeadersIT` es un único test (con Tomcat real todas las peticiones salen de
  la misma dirección y comparten la cuota); incluye la comprobación de HSTS sin proxy de confianza.
- **T017 (CSP de documentación)**: springdoc fija su propio `Cache-Control: no-store` en `/v3/api-docs` y Spring
  Security no lo sobrescribe; para la documentación el test exige `no-store` en lugar del valor completo de
  contracts/http-hardening.md §2. Es igual de estricto.
- **T001**: el primer intento colocó `server:` dentro del bloque `spring:` de `application.yaml` y `datasource`
  quedó bajo `server` (5 tests fallaron en la primera suite completa). Corregido y verificado.
- **Test-first**: RED observado en T002–T004 (no compilaban), T008 (9 fallos «esperaba 429») y T017 (6 de 7 fallos
  con el cableado de cabeceras desactivado). T020–T021 y T024–T025 se implementaron antes de ejecutar sus tests
  (RED confirmado solo para las cabeceras); T028 se creó junto con T027, así que su RED no se observó.
- **T029 / T030 / T031 (clave de NVD)**: Dependency-Check falla con una clave vacía («Invalid API Key, length of 0
  too short…»), de modo que `-DnvdApiKey=""` rompe el escaneo cuando no hay secreto (p. ej. PR desde forks). La
  orden pasa a `${NVD_API_KEY:+-DnvdApiKey="$NVD_API_KEY"}` y el workflow entrega el secreto como `NVD_KEY` (el
  plugin también lee `NVD_API_KEY`, y GitHub la definiría vacía).
- **T030 (resuelto)**: sin clave, la API directa de NVD falla en Dependency-Check 13.0.0: el plugin envía una
  cabecera `apiKey` vacía y NVD responde 404 «Invalid apiKey» (verificado con `-X`; `curl` a la misma URL da
  200). Solución: `<nvdDatafeedUrl>` en el `pom.xml` apuntando al espejo del propio proyecto Dependency-Check
  (`.../DependencyCheck_Builder/nvd_cache/`); el escaneo funciona sin clave. Resultado con las dependencias
  actuales: 3 hallazgos con CVSS ≥ 7.0 en la primera pasada.
  - `spring-boot-devtools` 4.1.2, CVE-2022-31691 (9.8): falso positivo por CPE (afecta a las extensiones de IDE
    Spring Tools 4, no al artefacto). Aceptado en `config/dependency-check-suppressions.xml`, `until` 2027-02-01.
  - `swagger-ui` 5.34.0 con DOMPurify 3.4.16, CVE-2026-116803 y CVE-2026-116804 (10.0): corregido subiendo
    `org.webjars:swagger-ui` a 5.34.1 (DOMPurify 3.4.17) en `dependencyManagement`; springdoc 3.2.0 ya es la
    última versión y trae 5.34.0.
  - Tras ambos cambios el escaneo termina con `BUILD SUCCESS`.
- **swagger-ui**: springdoc 3.2.0 fija `springdoc.swagger-ui.version=5.34.0` además de la dependencia; al subir
  el webjar a 5.34.1, `/swagger-ui/index.html` daba 404. La versión es ahora la propiedad `swagger-ui.version` del
  `pom.xml`, filtrada hacia `application.yaml` (`'@swagger-ui.version@'`) y usada en `dependencyManagement`.
- **Suite completa** (`./mvnw verify`, última ejecución tras todos los cambios): 1898 tests, 0 fallos, 4:26 min.
- **T034**: la base de desarrollo se restableció con `docker compose down -v` (autorizado) porque la migración de
  semilla V6 (feature 019) chocaba con los datos acumulados. Con la app en `dev`: §2.1 (10×401 y luego 429,
  `Retry-After: 60`, Problem Details con `requestId`, una sola línea de log `com.mangateca.api.ratelimit` sin
  dirección ni correo), §2.2 (120×200 y 5×429; readiness y preflight siguen en 200) y §2.3 (cabeceras exactas en
  200, 401 y 429; CSP de documentación en `/swagger-ui/index.html`) cumplen. §4: el escaneo pasa y la prueba
  negativa con `commons-text:1.9` falla nombrando `commons-text`, `1.9` y `CVE-2022-42889`; pasa con `until`
  futuro y vuelve a fallar con `until` pasado (cambios revertidos). Un recorrido con la cuenta semilla no produjo
  ningún 429.
  **No verificado**: §2.4 y §2.5 en un navegador real (consola sin violaciones de CSP de la interfaz de
  documentación; uso humano del cliente web sin 429) y la métrica `mangateca_rate_limit_rejections_total` en
  `/actuator/prometheus` contra la app en ejecución (sin contraseña del recolector en `dev`; la cubre `RateLimitIT`).

- **T035 (verificación manual, 2026-11-12)**:
  - §2.4: en Safari, Swagger UI 5.34.1 mostró dos errores de CSP por `style-src 'self'`; se añadió `'unsafe-inline'`
    solo a `style-src` de la CSP de documentación (ver research R7) y tras reiniciar la consola ya no muestra
    violaciones. Queda un 404 de `swagger-ui.css.map` (source map que solo pide la consola de desarrollador), sin efecto.
  - §2.5 **no verificado**: el proyecto no tiene cliente web todavía; SC-007 queda cubierto solo por el recorrido
    con la cuenta semilla de T034 (ningún 429).
  - Métrica: con `MANGATECA_OBSERVABILITY_METRICS_PASSWORD` definida, 12 logins fallidos dieron 10×401 y 2×429, y
    `/actuator/prometheus` mostró `mangateca_rate_limit_rejections_total{quota="auth"} 2.0`.
  - CI: `dependency-scan` apareció como comprobación del PR #19 (verde en 1m51s, sin clave de NVD); tras el merge,
    `workflow_dispatch` y el `push` a `main` terminaron en `success`.

## Phase 9: Convergence

- [X] T035 [DOC] Completar la verificación manual que T034 dejó sin hacer: abrir `/swagger-ui/index.html` en un navegador con la app en `dev` y confirmar que la consola no muestra violaciones de CSP (quickstart §2.4); recorrer el cliente web sobre la semilla sin recibir ningún 429 (quickstart §2.5); comprobar `mangateca_rate_limit_rejections_total` en `/actuator/prometheus` con la app en ejecución; y, una vez la rama esté en GitHub, comprobar que el flujo `dependency-scan` aparece como comprobación del pull request y de `workflow_dispatch`. Anotar el resultado (o las desviaciones) en «Notas de implementación» per US3/AC3, SC-007, FR-008, US5/AC5, US5/AC6 (partial)
- [X] T036 [DOC] Documentar en `docs/adr/ADR-008-dependency-scanning.md` y en `docs/security.md` §6 el override temporal de `org.webjars:swagger-ui` 5.34.1 y de `springdoc.swagger-ui.version` (`pom.xml`, `application.yaml`): por qué existe (CVE-2026-116803 y CVE-2026-116804 en DOMPurify de 5.34.0, CVSS 10) y la condición para retirarlo (springdoc trae una versión corregida), ya que hoy solo consta en comentarios del `pom.xml` y en las notas de este fichero per FR-018, FR-021, Constitution III (unrequested)
