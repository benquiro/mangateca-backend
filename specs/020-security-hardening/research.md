# Research: Security Hardening

**Feature**: `020-security-hardening` | **Fecha**: 2026-11-12 | **Constitución**: v6.0.0

Estado del código verificado el 2026-11-12 (rutas relativas a `src/main/java/com/mangateca/api/`):

- `platform/security/SecurityConfiguration` define la cadena principal: CORS por lista
  (`CorsProperties`), CSRF desactivado, sesión `STATELESS`, `permitAll` para `ERROR`, `health`,
  `info`, `/v3/api-docs/**`, `/swagger-ui.html` y `/swagger-ui/**`, resource server JWT y Problem
  Details para 401/403. No configura `headers(...)`: solo aplica los valores por defecto de Spring
  Security (`nosniff`, `X-Frame-Options: DENY`, `Cache-Control: no-cache, no-store…`, HSTS en
  peticiones seguras).
- `platform/security/MetricsSecurityConfiguration` define una segunda cadena `@Order(0)` solo para
  `/actuator/prometheus`, también con las cabeceras por defecto.
- **Hay tres cadenas más, en otros módulos** (corrección tras `/speckit-analyze`), todas con
  `permitAll`, CORS, CSRF desactivado y sin resource server (no validan el token):
  - `identity/config/IdentitySecurityConfiguration.authSecurityFilterChain` (`@Order(1)`): `POST` y
    `OPTIONS` de `/api/v1/auth/register`, `/login`, `/refresh` y `/logout`.
  - `catalog/config/CatalogSecurityConfiguration.catalogSecurityFilterChain` (`@Order(2)`): `GET`,
    `HEAD` y `OPTIONS` del catálogo público (`/api/v1/products`, `/api/v1/series`, …).
  - `inventory/config/InventorySecurityConfiguration.inventorySecurityFilterChain` (`@Order(3)`):
    `GET`, `HEAD` y `OPTIONS` de `/api/v1/stock-availabilities`.

  `platform` es un módulo cerrado (`@ApplicationModule` sin `Type.OPEN`) e `inventory` declara
  `allowedDependencies = "catalog"`: esos módulos no pueden importar tipos de `platform.security`.
- `CorsProperties` valida cada origen (http/https, sin ruta, nunca `*`); la lista vacía no permite
  ningún origen. CORS ya expone `Retry-After`.
- `identity/config/JwtKeyConfiguration` ya distingue entornos con
  `environment.matchesProfiles("dev | test")`: sin claves configuradas, genera un par efímero solo en
  `dev` o `test` y en cualquier otro caso falla al arrancar. Es el precedente de «producción por
  defecto».
- El `pom.xml` activa el perfil `test` para todos los tests (`maven-surefire-plugin`,
  `spring.profiles.active=test`) y el perfil `dev` en `spring-boot:run`.
- `identity/config/JwtKeyConfiguration.jwtDecoder` añade `AccessTokenStateValidator`, que consulta la
  base de datos (`findTokenStateById`) en cada token cuya firma es válida.
- `platform/observability/CorrelationIdFilter` se registra con `HIGHEST_PRECEDENCE`, antes de la
  cadena de seguridad; deja el identificador en el atributo `CorrelationId.REQUEST_ATTRIBUTE`.
- `identity/application/AccountLockedException` ya responde 429 con `Retry-After` (bloqueo al cambiar
  la contraseña); `docs/api/openapi.json` lo declara en esa operación.
- Métricas con prefijo `mangateca.` (`mangateca.auth.login.failures`, `mangateca.auth.lockouts`).
- `Clock` es un bean (`Clock.systemUTC()`) en `identity/config/IdentitySecurityConfiguration`.
- No hay `.github/`, Dockerfile ni artefactos de despliegue multi-instancia; solo `compose.yaml` de
  desarrollo.

## R1. Algoritmo del límite: registro deslizante de marcas de tiempo

- **Decision**: por cada cliente y cuota, un búfer circular con las marcas de tiempo (milisegundos)
  de las últimas `N` peticiones **atendidas**, donde `N` es la cuota. Una petición se atiende si hay
  menos de `N` marcas o si la más antigua tiene 60 s o más; si no, se rechaza con
  `Retry-After = ceil((más antigua + 60 s − ahora) / 1 s)`, mínimo 1. Los rechazos no se registran
  en el búfer.
- **Rationale**: es la única forma exacta de cumplir FR-001 («en cualquier intervalo de 60
  segundos»): cada decisión es O(1) (comparar la marca más antigua) y el `Retry-After` es exacto
  (FR-005). Como solo cuentan las atendidas, un cliente que insiste no alarga su propio bloqueo y
  SC-001 se cumple: de 1.000 inicios de sesión se evalúan como máximo 10.
- **Alternatives considered**:
  - *Cubo de fichas (token bucket)*, p. ej. Bucket4j: con capacidad `N` y recarga de `N` por minuto
    admite hasta `2N` en 60 s (gastar el cubo lleno en el segundo 59 y la recarga en el 60). Viola
    FR-001. Además es una dependencia nueva.
  - *Ventana fija por minuto*: permite `2N` en el cambio de minuto; la clarificación la descartó.
  - *Contador de ventana deslizante aproximado* (dos ventanas ponderadas): no es exacto; puede
    admitir más de `N` en un intervalo.
- **Coste aceptado**: memoria de hasta `N` `long` por cliente activo (≈1 KB con la cuota general de
  120). El búfer se crea con capacidad pequeña y crece hasta `N` solo si el cliente la usa, así que un
  atacante que rota direcciones con una petición por dirección cuesta una entrada pequeña por
  dirección durante 60 s.

## R2. Estado en memoria acotado sin dependencias

- **Decision**: `ConcurrentHashMap<ClientKey, ClientWindow>`. Toda lectura/escritura de una ventana
  ocurre dentro de `compute(key, …)`, que es atómico por clave. Cada 10 s como máximo, la primera
  petición que gana un `compareAndSet` sobre la marca del último barrido recorre las claves y elimina
  con `computeIfPresent(key, …)` las ventanas cuya última petición atendida o rechazada tiene 60 s o
  más (FR-002b). La hora sale del bean `Clock` existente.
- **Rationale**: capacidades nativas de Java (Constitución III). `compute`/`computeIfPresent`
  serializan el barrido con la decisión de esa misma clave: no se pierde ninguna marca por una
  carrera entre barrido y petición. Una ventana inactiva 60 s ya no influye en su cuota, así que
  descartarla no cambia ninguna decisión. Retraso máximo del descarte: 70 s.
- **Alternatives considered**:
  - *Caffeine `expireAfterAccess`*: resuelve la expiración, pero es una dependencia nueva para algo
    que cubren 15 líneas nativas.
  - *`@Scheduled` para el barrido*: añade dependencia de la configuración de scheduling (que en tests
    se desactiva para otros jobs) y un hilo; el barrido amortizado no necesita nada.
  - *Tope duro de entradas*: no lo pide la spec y expulsaría clientes legítimos bajo ataque.
- **Instancia única (FR-002a)**: los contadores son por proceso; se documenta en
  `docs/security.md` que varias instancias quedan fuera de alcance.

## R3. Posición del filtro y clave del cliente

- **Decision**: `RateLimitFilter` (`OncePerRequestFilter`, no se registra como filtro del servlet)
  se añade a **las cinco cadenas** con un único bean `Customizer<HttpSecurity>` declarado en
  `SecurityConfiguration` (`httpSecurityHardening`), que hace
  `http.addFilterAfter(new RateLimitFilter(…), BearerTokenAuthenticationFilter.class)`. Spring
  Security 7.1 aplica todo bean `Customizer<HttpSecurity>` a cada `HttpSecurity` antes de
  entregarlo a la cadena («Modular HttpSecurity Configuration», referencia de Spring Security 7.1.1),
  así que las cadenas de identity, catalog e inventory lo reciben sin importar nada de `platform`.
  `addFilterAfter` ordena por `FilterOrderRegistration`, que conoce `BearerTokenAuthenticationFilter`
  aunque la cadena no lo contenga (verificar en T010; si no, usar
  `addFilterBefore(…, AuthorizationFilter.class)`, presente en las cinco cadenas). En ese punto:
  - si la ruta es una de las cuatro de autenticación → cuota `AUTH`, clave = dirección (FR-003);
  - si hay un `JwtAuthenticationToken` en el contexto → cuota `GENERAL`, clave = `sub` (cuenta).
    Solo ocurre en la cadena principal, la única con resource server;
  - en otro caso (anónimo, o ruta anónima de catalog/inventory aunque lleve token) → cuota
    `GENERAL`, clave = dirección (clarificación de FR-003).

  Las peticiones con token **inválido** nunca llegan al filtro: el `BearerTokenAuthenticationFilter`
  las rechaza antes. Para contarlas contra la dirección (caso borde de la spec), el resource server
  recibe un punto de entrada propio, `RateLimitedAuthenticationEntryPoint`, que antes de responder
  401 consume cuota de la dirección (la cuota de la ruta: `AUTH` o `GENERAL`) y, si está agotada,
  responde 429. El punto de entrada general (`exceptionHandling`) no cambia, así que una petición
  anónima a una ruta protegida se cuenta una sola vez (en el filtro).
- **Rationale**:
  - El filtro corre antes de `AuthorizationFilter` y del controlador: una petición rechazada no
    llega a `AuthenticationService.login`, así que no toca intentos fallidos ni bloqueos (FR-006).
  - Reutiliza la autenticación que Spring ya hizo: no decodifica el JWT dos veces ni repite la
    consulta de `AccessTokenStateValidator` a la base de datos.
  - Las comprobaciones previas CORS las responde el `CorsFilter`, que va antes en la cadena; el
    filtro además las excluye con `CorsUtils.isPreFlightRequest` (FR-007).
  - El filtro también llega a la cadena de `/actuator/prometheus`, pero `Quota.classify` excluye
    `/actuator/**` (health, info y prometheus), así que no cuenta ni rechaza nada ahí (FR-007).
  - `OncePerRequestFilter` no filtra el despacho `ERROR`: una petición se cuenta una vez.
- **Alternatives considered**:
  - *Un `Customizer` público de `platform.security` importado por cada módulo en su cadena*: rompe
    Modulith (`platform` cerrado, `inventory` solo depende de `catalog`) y obliga a tocar tres
    módulos; cualquier cadena nueva podría olvidarlo.
  - *Fusionar las cadenas de módulo en la principal*: cambia la autorización de tres módulos; fuera
    del alcance de esta feature.
  - *Añadir el resource server a las cadenas públicas para contar por cuenta*: un token caducado
    haría fallar con 401 la lectura del catálogo, que hoy funciona (FR-022).
  - *Filtro antes de `BearerTokenAuthenticationFilter` que valida el JWT por su cuenta*: duplica la
    verificación de firma y, con el `JwtDecoder` existente, la consulta a la base de datos en cada
    petición autenticada. Validar con un segundo decoder «solo firma» obligaría a `platform` a
    conocer las claves de `identity`.
  - *Clave desde el `sub` sin verificar*: un atacante rotaría `sub` falsos para eludir el límite.
  - *Filtro del servlet fuera de Spring Security*: correría después de la cadena y no vería los
    401/403 que esta genera, ni el usuario autenticado de forma fiable.
  - *Interceptor de MVC*: no ve las peticiones rechazadas por seguridad ni las 404 de recursos.
- **Constitución V**: el filtro no autentica (no crea ni modifica la `Authentication`); solo lee la
  que dejó el resource server. No es un «filtro servlet manual de autenticación».
- **Riesgo residual aceptado**: una petición con un token bien firmado pero revocado sigue costando
  la consulta de `AccessTokenStateValidator` aunque la dirección haya agotado la cuota (se responde
  429 tras validar). Requiere un token emitido por el sistema y caduca en ~15 min; un token falsificado
  falla en la firma, antes de cualquier consulta.

## R4. Dirección de red y proxy de confianza (FR-004)

- **Decision**: la dirección es `HttpServletRequest.getRemoteAddr()`. Por defecto se fija
  `server.forward-headers-strategy: none` en `application.yaml`. Detrás de un proxy de confianza, el
  despliegue declara `SERVER_FORWARD_HEADERS_STRATEGY=native` y
  `SERVER_TOMCAT_REMOTEIP_INTERNAL_PROXIES=<regex de las direcciones del proxy>`; Tomcat
  (`RemoteIpValve`) reescribe entonces la dirección remota y el esquema solo si la conexión viene de
  ese proxy, e ignora `X-Forwarded-For` en cualquier otro caso.
- **Rationale**: capacidad nativa de Spring Boot y Tomcat, sin código. Fijar `none` de forma
  explícita es necesario: Spring Boot activa `NATIVE` automáticamente en plataformas cloud
  detectadas, y la lista de proxies internos por defecto de Tomcat confía en todas las redes privadas
  (10/8, 172.16/12, 192.168/16…), lo que permitiría falsificar la dirección desde dentro de la red.
  Con `native`, `X-Forwarded-Proto` de un proxy de confianza también marca la petición como segura,
  y así se emite HSTS detrás de un proxy que termina TLS (R6).
- **Alternatives considered**:
  - *Propiedad propia (`mangateca.rate-limit.trusted-proxies`) y lectura manual de
    `X-Forwarded-For`*: duplica lo que hace Tomcat, y el resto de la aplicación (esquema, HSTS,
    `Location`) seguiría sin conocer el proxy.
  - *`ForwardedHeaderFilter` de Spring (`framework`)*: confía en las cabeceras de cualquier origen;
    no permite restringir a un proxy.
- **Fuente**: Spring Boot 4.1 how-to «Running Behind a Front-end Proxy Server» y «Deploying to the
  Cloud › Security considerations».

## R5. Respuesta 429, métrica y log

- **Decision**:
  - 429 escrito con el `ProblemDetailsResponseWriter` existente (`type: about:blank`,
    `title: Too Many Requests`, `detail: "Demasiadas peticiones. Vuelva a intentarlo más tarde."`,
    `instance`, `requestId`) y cabecera `Retry-After` en segundos (FR-005).
  - Métrica `mangateca.rate_limit.rejections` (contador), etiqueta única `quota` = `auth` | `general`
    (FR-008).
  - Log `INFO` en el logger `com.mangateca.api.ratelimit` solo en la transición atendido → rechazado
    (la ventana guarda un indicador `rejecting`, que se limpia al atender de nuevo), con claves
    `rate_limit.quota`, `url.path` (ruta sin query string) y el `requestId` del MDC (FR-008a). Nunca
    dirección, cuenta ni token.
- **Rationale**: reutiliza la serialización y el identificador de correlación de los filtros de
  seguridad; dimensiones finitas y sin PII (Higiene Operacional).
- **Alternatives considered**: lanzar una `ErrorResponseException` y dejar que la resuelva el
  `@RestControllerAdvice`: no hay `DispatcherServlet` en un filtro.

## R6. Cabeceras de seguridad (FR-009 a FR-012)

- **Decision**: un `Customizer<HeadersConfigurer<HttpSecurity>>` (`SecurityHeaders`, no bean) que
  el bean `Customizer<HttpSecurity>` de R3 aplica con `http.headers(new SecurityHeaders())` a **las
  cinco** cadenas (principal, `/actuator/prometheus`, identity, catalog e inventory), sin modificar
  ninguna de ellas:
  - `contentTypeOptions` y `cacheControl` por defecto (ya activos);
  - `frameOptions(deny)`;
  - `referrerPolicy(NO_REFERRER)`;
  - `httpStrictTransportSecurity(maxAgeInSeconds(31_536_000).includeSubDomains(true))`, que Spring
    escribe solo en peticiones seguras;
  - `permissionsPolicyHeader(p -> p.policy("camera=(), microphone=(), geolocation=()"))`;
  - CSP mediante dos `DelegatingRequestMatcherHeaderWriter`: la de la documentación (R7) para las
    rutas de springdoc y `default-src 'none'; frame-ancestors 'none'` para el resto.
- **Rationale**:
  - El `HeaderWriterFilter` va antes que `CorsFilter`, el filtro del límite y los puntos de entrada,
    y escribe al confirmar la respuesta: cubre 401, 403 (CORS y autorización), 404, 405 y 429
    (FR-009). La cadena principal también se aplica al despacho `ERROR`.
  - `permissionsPolicy(...)` está **deprecado** en Spring Security 7.1.2 (verificado en el bytecode
    de `spring-security-config-7.1.2.jar`); su sustituto es `permissionsPolicyHeader(...)`. Usar el
    deprecado rompería el build (`-Xlint:all` + `failOnWarning`) y la Constitución III.
  - HSTS se deja activo en todos los entornos: Spring solo lo escribe en peticiones seguras, que en
    desarrollo (`http://localhost`) no existen. Así los tests (perfil `test`, petición `secure`)
    verifican lo mismo que producción sin un contexto de producción.
- **Alternatives considered**:
  - *Una cadena más solo para la documentación*: separaría también CORS, CSRF y autorización
    para cambiar una cabecera.
  - *`.headers(...)` en cada cadena*: obligaría a los módulos a importar `platform.security` (ver R3).
  - *`Cross-Origin-Opener-Policy` / `Cross-Origin-Resource-Policy`*: no los pide FR-010; quedan fuera.

## R7. Documentación interactiva (FR-011, FR-011a)

- **Decision**:
  - `application.yaml` (producción): `springdoc.api-docs.enabled: false` y
    `springdoc.swagger-ui.enabled: false`. Las rutas siguen en `permitAll`, así que responden 404 por
    el manejador de recursos, igual que una ruta pública inexistente. Una ruta inexistente **no**
    pública responde 401 sin token (`anyRequest().authenticated()`); por eso FR-011a dice «ruta
    pública inexistente».
  - `application-dev.yaml` y `src/test/resources/application-test.yaml`: ambas a `true`.
  - CSP de la documentación (`/swagger-ui.html`, `/swagger-ui/**`, `/v3/api-docs/**`):
    `default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'self'; font-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'`.
- **Rationale**: springdoc sirve Swagger UI desde el mismo origen, con el inicializador en un fichero
  `.js` propio (sin script en línea); los iconos SVG van como `data:`. React aplica estilos por CSSOM,
  que la CSP no bloquea. Si la comprobación del navegador del quickstart muestra una violación, se
  añade la fuente mínima y se documenta aquí.
- **Ajuste tras T035 (navegador)**: Swagger UI 5.34.1 en Safari mostró dos errores «Refused to apply a stylesheet
  because its hash, its nonce, or 'unsafe-inline' does not appear in the style-src directive» (`index.html`). La
  fuente mínima es `'unsafe-inline'` en `style-src`: el HTML no trae estilos en línea, así que los genera el JS de la
  interfaz y no se pueden fijar con un hash. Es aceptable porque la documentación solo se sirve en `dev` y `test`
  (FR-011a) y `script-src` sigue siendo `'self'`. El 404 de `swagger-ui.css.map` es un *source map* que solo pide
  la consola de desarrollador y no afecta a la interfaz.
- **Atención**: quitar el `permitAll` de la documentación en producción convertiría el 404 en 401
  (la cadena exige autenticación para lo demás); la spec pide 404.
- **Contrato versionado**: `OpenApiContractIT` corre con el perfil `test` y sigue generando y
  comparando `docs/api/openapi.json`.

## R8. Producción por defecto y validación de CORS (FR-012a, FR-013 a FR-015)

- **Decision**: entorno relajado ⇔ `environment.matchesProfiles("dev | test")`, la misma expresión
  que `JwtKeyConfiguration`. `CorsProperties` gana un método `requireProductionOrigins()` que lanza
  `IllegalStateException`:
  - lista vacía → `"La propiedad mangateca.cors.allowed-origins está vacía: producción exige al menos un origen https (MANGATECA_CORS_ALLOWED_ORIGINS)."`
  - origen `http` → `"Origen no permitido en producción en mangateca.cors.allowed-origins: 'http://…'. Producción solo admite orígenes https."`

  `SecurityConfiguration.corsFilter` lo invoca cuando el entorno no es relajado; el contexto no
  arranca.
- **Rationale**: misma convención de entornos que el proyecto ya usa (Assumptions de la spec), sin
  propiedad nueva. La validación de formato existente (FR-015) no cambia y sigue en el constructor
  del record.
- **Alternatives considered**:
  - *Perfil `prod` explícito*: haría que un despliegue sin perfil fuera inseguro; contradice FR-012a.
  - *Validar en `@ConfigurationProperties` con `@Validated`*: el record no conoce los perfiles.

## R9. Herramienta de escaneo: OWASP Dependency-Check (plugin Maven)

- **Decision**: `org.owasp:dependency-check-maven` 13.0.0, declarado en `<build><plugins>` sin
  ejecución ligada al ciclo de vida (no ralentiza `./mvnw verify`), con:
  - `failBuildOnCVSS` = `7` (FR-018: CVSS ≥ 7.0 falla; < 7.0 se informa sin fallar, FR-020);
  - `suppressionFiles` = `config/dependency-check-suppressions.xml` (FR-019);
  - `formats` = `HTML`, `JSON` (informe con dependencia, versión e identificador);
  - `ossindexAnalyzerEnabled` = `false` (OSS Index exige credenciales propias);
  - `assemblyAnalyzerEnabled` = `false` (no hay binarios .NET);
  - clave de la API de NVD por la propiedad `nvdApiKey`, pasada en la línea de órdenes
    (`-DnvdApiKey=…`) desde la variable `NVD_API_KEY`; nunca versionada.

  Ejecución: `./mvnw -B dependency-check:check ${NVD_API_KEY:+-DnvdApiKey="$NVD_API_KEY"}` en local y en CI (FR-021b).
- **Rationale**:
  - Se ejecuta con el Maven Wrapper del proyecto, sin binarios externos; analiza dependencias
    directas y transitivas resueltas por Maven (FR-017).
  - `<suppress until="YYYY-MM-DDZ">` con `<notes>` implementa la caducidad por hallazgo (FR-019a): al
    pasar la fecha, la supresión se ignora y el hallazgo vuelve a hacer fallar el escaneo.
  - Umbral CVSS nativo y exacto, con un solo parámetro.
- **Alternatives considered**:
  - *OSV-Scanner*: soporta `effectiveUntil` por hallazgo, pero no tiene umbral de gravedad: falla con
    cualquier vulnerabilidad, incluidas medias y bajas (incumple FR-020 sin un script propio). Es un
    binario externo.
  - *Trivy*: tiene umbral (`--severity HIGH,CRITICAL`) y caducidad (`.trivyignore.yaml`), pero es un
    binario externo que reconstruye el árbol de Maven por su cuenta.
  - *Dependabot / GitHub dependency review*: no se ejecuta en local (FR-021b) ni tiene caducidad por
    hallazgo.
- **Coste aceptado**: la primera descarga de la base de NVD tarda minutos (más sin clave:
  `nvdApiDelay` 8000 ms frente a 3500 ms). En CI se cachea `~/.m2/repository/org/owasp/dependency-check-data`.
  Requiere un ADR (Constitución III): `docs/adr/ADR-008-dependency-scanning.md`.
- **Fuente**: documentación de Dependency-Check 13.0.0 (`general/suppression.html`,
  `dependency-check-maven/configuration.html`).

## R10. Máximo de 90 días por hallazgo aceptado (FR-019, FR-019a)

- **Decision**: cada `<suppress>` del fichero debe llevar `until` y, en `<notes>`, una línea
  `Aceptado: YYYY-MM-DD` seguida de la justificación. Un test unitario
  (`DependencyCheckSuppressionsTests`, parser DOM del JDK, sin Spring) falla si alguna entrada no tiene
  `until`, no tiene la fecha de aceptación, no tiene justificación o si `until` supera la aceptación
  en más de 90 días.
- **Rationale**: Dependency-Check aplica la caducidad pero no limita su duración; el test hace
  cumplir el máximo en `./mvnw verify` sin herramientas extra. El fichero vacío (solo la raíz) es
  válido.
- **Alternatives considered**: comprobarlo en el flujo de CI con un script: no se ejecutaría en el
  build local.

## R11. Integración continua (FR-021a)

- **Decision**: `.github/workflows/dependency-scan.yml` con disparadores `pull_request` (rama `main`),
  `push` (rama `main`), `schedule` semanal (`cron: '0 6 * * 1'`, lunes 06:00 UTC) y
  `workflow_dispatch`. Un trabajo en `ubuntu-latest`: `actions/checkout`, `actions/setup-java`
  (Temurin 25, caché de Maven), `actions/cache` para la base de Dependency-Check, el escaneo y
  `actions/upload-artifact` con los informes (también si falla). `permissions: contents: read`.
  Acciones fijadas por SHA de commit completo con la versión en comentario. Secreto del repositorio
  `NVD_API_KEY` (los PR desde forks no lo reciben y el escaneo funciona, más lento).
- **Rationale**: el resultado aparece como comprobación del PR o de la ejecución programada; un fallo
  programado lo notifica GitHub al mantenedor. Fijar por SHA protege la cadena de suministro del
  propio flujo.
- **Fuera de alcance** (spec, Assumptions): compilar y ejecutar los tests en CI.

## R12. Cuotas configurables y valores por entorno (FR-002, SC-007)

- **Decision**: `RateLimitProperties` (`@ConfigurationProperties("mangateca.rate-limit")`, record):
  `auth-requests-per-minute` (defecto 10) y `general-requests-per-minute` (defecto 120), ambos ≥ 1
  (validado en el constructor compacto; un valor inválido impide arrancar). Variables de entorno:
  `MANGATECA_RATE_LIMIT_AUTH_REQUESTS_PER_MINUTE` y `MANGATECA_RATE_LIMIT_GENERAL_REQUESTS_PER_MINUTE`.
  - `application-test.yaml`: `100000` en ambas. El contexto de Spring se reutiliza entre clases de
    test y todas las peticiones de MockMvc salen de `127.0.0.1`: con los valores por defecto,
    `AuthFlowIT` y compañía agotarían la cuota de autenticación. Los tests del límite fijan cuotas
    bajas con `@TestPropertySource` (contexto propio).
  - `application-dev.yaml`: valores por defecto (SC-007 se valida en el quickstart).
- **Rationale**: FR-002 sin cambiar código; los tests existentes no cambian de comportamiento
  (FR-022).
- **Alternatives considered**: interruptor `enabled=false` en tests: no lo pide la spec y dejaría la
  cadena de tests distinta de la de producción.
