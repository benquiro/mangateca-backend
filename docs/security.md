# Seguridad: límite de peticiones, producción por defecto y escaneo de dependencias

Feature 020 (`specs/020-security-hardening`). Contrato HTTP completo:
[`specs/020-security-hardening/contracts/http-hardening.md`](../specs/020-security-hardening/contracts/http-hardening.md).

## 1. Límite de peticiones

Cada cliente tiene dos cuotas de peticiones **por minuto, en cualquier intervalo de 60 segundos** (ventana
deslizante exacta, no un contador que se reinicia cada minuto). Una petición rechazada no se ejecuta: no llega
al controlador ni cuenta como inicio de sesión fallido.

| Cuota | Rutas | Clave del cliente | Defecto |
|---|---|---|---|
| `auth` | `POST /api/v1/auth/register`, `/login`, `/refresh`, `/logout`, `/password-recovery-requests` y `/password-resets` | siempre la dirección de red | 10/min |
| `password_recovery` | cuota adicional en `POST /api/v1/auth/password-recovery-requests` | siempre la dirección de red | 10/h |
| `guest_cart_creation` | cuota adicional en `POST /api/v1/guest-carts` (feature 034) | siempre la dirección de red | 20/h |
| `newsletter` | cuota adicional compartida por `POST /api/v1/newsletter-subscriptions`, `/newsletter-subscription-confirmations` y `/newsletter-unsubscriptions` (feature 034) | siempre la dirección de red | 5/h |
| `contact` | cuota adicional de `POST /api/v1/contact-messages` (feature 034) | siempre la dirección de red | 5/h |
| `general` | cualquier otra petición | `sub` del JWT válido; si no hay token válido, la dirección | 120/min |

- Las rutas anónimas de identity, catálogo, inventario y reseñas (`GET /api/v1/products/{id}/reviews`) cuentan **siempre por dirección**, aunque la petición
  lleve token (esas cadenas no validan tokens).
- Un token inválido o caducado se cuenta contra la dirección.
- **Exentas**: `/actuator/**` (`health`, `info` y `prometheus`) y las comprobaciones previas CORS (`OPTIONS` con
  `Origin` y `Access-Control-Request-Method`).
- Respuesta al excederla: `429 Too Many Requests` en Problem Details con `Retry-After` (segundos enteros ≥ 1).
- **Cuota conjunta en Redis (feature 032)**: `SharedRateLimiter` evalúa la ventana deslizante de forma
  atómica en Redis mediante script Lua con reloj del servidor Redis (`redis.call('TIME')`), bajo claves
  con el identificador hasheado (`mangateca:ratelimit:{quota}:{sha256Hex(clientKey)}`). Nunca guarda IPs,
  `sub` ni tokens en claro en Redis.
- **Degradación si Redis no está disponible**: `RateLimitFilter` y `RateLimitedAuthenticationEntryPoint`
  respaldan automáticamente al limitador local en memoria por instancia para **todas** las cuotas (incluida
  `auth`), sin responder `503` y conservando el contrato de respuesta `429` + `Retry-After`. El estado se
  prueba periódicamente cada 5 s para recuperarse automáticamente al volver Redis.
- La conexión a Redis fuera del perfil `dev` exige contraseña (`MANGATECA_REDIS_PASSWORD`) y admite cifrado
  TLS activable con `MANGATECA_REDIS_SSL_ENABLED=true`.
- La memoria del respaldo local es proporcional a los clientes activos: las ventanas inactivas 60 s se descartan.

| Variable | Propiedad | Defecto |
|---|---|---|
| `MANGATECA_RATE_LIMIT_AUTH_REQUESTS_PER_MINUTE` | `mangateca.rate-limit.auth-requests-per-minute` | `10` (`60` en `dev`) |
| `MANGATECA_RATE_LIMIT_GENERAL_REQUESTS_PER_MINUTE` | `mangateca.rate-limit.general-requests-per-minute` | `120` (`600` en `dev`) |
| `MANGATECA_RATE_LIMIT_PASSWORD_RECOVERY_REQUESTS_PER_HOUR` | `mangateca.rate-limit.password-recovery-requests-per-hour` | `10` |
| `MANGATECA_RATE_LIMIT_GUEST_CART_CREATIONS_PER_HOUR` | `mangateca.rate-limit.guest-cart-creations-per-hour` | `20` (`600` en `dev`) |
| `MANGATECA_RATE_LIMIT_NEWSLETTER_REQUESTS_PER_HOUR` | `mangateca.rate-limit.newsletter-requests-per-hour` | `5` (`600` en `dev`) |
| `MANGATECA_RATE_LIMIT_CONTACT_REQUESTS_PER_HOUR` | `mangateca.rate-limit.contact-requests-per-hour` | `5` (`600` en `dev`) |

Un valor menor que 1 impide arrancar. Los tests usan `100000` en el perfil `test`.

## 2. Proxy de confianza

La dirección del cliente es la de la conexión TCP. Por defecto `server.forward-headers-strategy` es `none`:
`X-Forwarded-For` y `X-Forwarded-Proto` se **ignoran**, así que no se puede evadir el límite falsificándolas.

Detrás de un proxy o balanceador que controlas:

```bash
MANGATECA_FORWARD_HEADERS_STRATEGY=native
MANGATECA_TRUSTED_PROXIES='10\.0\.0\.5'   # regex con las direcciones del proxy de confianza
```

> **Aviso**: si activas `native` sin `MANGATECA_TRUSTED_PROXIES`, Tomcat confía por defecto en
> todas las redes privadas (10/8, 172.16/12, 192.168/16…) y cualquier equipo de esa red podría falsificar la
> dirección. Define siempre la lista de proxies de confianza en producción.

## 3. Producción por defecto y aislamiento de perfiles

«Producción» es cualquier entorno **sin** perfil `dev` ni `test` (la misma convención que las claves JWT).

- **Aislamiento exclusivo del perfil `dev`**: `DevProfileIsolationValidator` (en `SecurityConfiguration`)
  y `JwtKeyConfiguration` rechazan el arranque con `IllegalStateException` si `dev` se combina con
  cualquier otro perfil (`dev,prod`, `dev,staging`, `dev,test`).
- **Cookie `refresh_token`**: `RefreshCookieFactory` emite y limpia la cookie siempre con `HttpOnly=true`,
  `Secure=true` y `SameSite=Strict` en todos los entornos (incluyendo `dev`).
- **Retención de `refresh_tokens`**: la limpieza programada (`P7D` tras `expires_at`) conserva todos los
  tokens rotados o revocados dentro de su vigencia más la ventana de retención (desvinculando
  `replaced_by = NULL` antes de borrar filas vencidas) para mantener intacta la detección de robo de
  familia en `/api/v1/auth/refresh`.
- **CORS**: `MANGATECA_CORS_ALLOWED_ORIGINS` es obligatoria y solo admite orígenes `https`. Si no, la aplicación
  no arranca:
  - `La propiedad mangateca.cors.allowed-origins está vacía: producción exige al menos un origen https (MANGATECA_CORS_ALLOWED_ORIGINS).`
  - `Origen no permitido en producción en mangateca.cors.allowed-origins: 'http://x'. Producción solo admite orígenes https.`
- **Documentación interactiva**: `/v3/api-docs/**` y `/swagger-ui/**` responden 404 (solo se sirven en `dev` y
  `test`).
- **HSTS**: `Strict-Transport-Security` solo en peticiones seguras (TLS directo, o `X-Forwarded-Proto: https` de un
  proxy de confianza).

## 4. Cabeceras de seguridad

En toda respuesta de las seis cadenas de seguridad, errores incluidos:

| Cabecera | Valor |
|---|---|
| `X-Content-Type-Options` | `nosniff` |
| `X-Frame-Options` | `DENY` |
| `Referrer-Policy` | `no-referrer` |
| `Content-Security-Policy` | `default-src 'none'; frame-ancestors 'none'` (la documentación en `dev`/`test` lleva una CSP propia, todo del mismo origen) |
| `Permissions-Policy` | `camera=(), microphone=(), geolocation=()` |
| `Cache-Control` / `Pragma` / `Expires` | `no-cache, no-store, max-age=0, must-revalidate` / `no-cache` / `0` |
| `Strict-Transport-Security` | `max-age=31536000 ; includeSubDomains`, solo en peticiones seguras |

La documentación interactiva conserva el `Cache-Control: no-store` que fija springdoc.

## 5. Observabilidad del límite

- Métrica `mangateca_rate_limit_rejections_total{quota="auth"|"general"}` en `/actuator/prometheus`. Sin otras
  etiquetas: nunca lleva la dirección ni la cuenta.
- Log `INFO` del logger `com.mangateca.api.ratelimit`, mensaje `Cuota de peticiones agotada`, con
  `rate_limit.quota` y `url.path` (sin query string) y el `requestId`. Una sola línea por transición de
  «atendido» a «rechazado», no por cada petición rechazada. Nunca registra dirección, cuenta ni token.

Ver [`observability.md`](observability.md).

## 6. Escaneo de dependencias

Decisión y alternativas: [`adr/ADR-008-dependency-scanning.md`](adr/ADR-008-dependency-scanning.md).

```bash
./mvnw -B dependency-check:check ${NVD_API_KEY:+-DnvdApiKey="$NVD_API_KEY"}
```

- Falla con un hallazgo de CVSS ≥ 7.0 sin aceptar; los de gravedad menor se listan sin fallar. Informes en
  `target/dependency-check-report.{html,json}`.
- **No hace falta clave de NVD**: el `pom.xml` fija `nvdDatafeedUrl` al espejo de datos de NVD que mantiene el
  propio proyecto Dependency-Check. La API directa de NVD falla en la versión 13.0.0 sin clave (el plugin envía
  una cabecera `apiKey` vacía y NVD responde 404 «Invalid apiKey»). La primera ejecución descarga la base
  (unos minutos). `NVD_API_KEY` sigue siendo opcional y nunca se versiona; la orden la pasa solo si está definida.
- No forma parte de `./mvnw verify`.

### Hallazgos aceptados

Se registran en `config/dependency-check-suppressions.xml`. Cada entrada lleva `until` (`YYYY-MM-DDZ`), una línea
`Aceptado: YYYY-MM-DD`, una `Justificación:`, `packageUrl` y `vulnerabilityName`:

```xml
<suppress until="2027-02-01Z">
  <notes><![CDATA[
  Aceptado: 2026-11-12
  Justificación: por qué no es explotable en Mangateca o por qué no hay versión corregida
  ]]></notes>
  <packageUrl regex="true">^pkg:maven/GRUPO/ARTEFACTO@.*$</packageUrl>
  <vulnerabilityName>CVE-AAAA-NNNNN</vulnerabilityName>
</suppress>
```

- **Máximo 90 días** entre la aceptación y `until`; `DependencyCheckSuppressionsTests` lo hace cumplir en
  `./mvnw verify`.
- **Renovar**: reevalúa el hallazgo y, si sigue siendo aceptable, cambia `Aceptado` y `until` (de nuevo ≤ 90 días).
  Pasado `until`, Dependency-Check ignora la entrada y el hallazgo vuelve a fallar.
- **Retirar**: borra la entrada (por ejemplo, al subir la dependencia a una versión corregida).

### Override temporal de `swagger-ui`

springdoc 3.2.0 trae `org.webjars:swagger-ui` 5.34.0, con DOMPurify 3.4.16 (CVE-2026-116803 y CVE-2026-116804,
CVSS 10). Mientras springdoc no publique una versión corregida, el proyecto fija 5.34.1 (DOMPurify 3.4.17):

- `pom.xml`: propiedad `swagger-ui.version` y entrada en `dependencyManagement`.
- `src/main/resources/application.yaml`: `springdoc.swagger-ui.version: '@swagger-ui.version@'` (springdoc fija
  5.34.0 por su cuenta; sin esta línea la interfaz da 404).
- **Retirar** cuando springdoc traiga un `swagger-ui` corregido: borra los tres puntos anteriores y vuelve a
  ejecutar el escaneo. Detalle en [`adr/ADR-008-dependency-scanning.md`](adr/ADR-008-dependency-scanning.md).

### Integración continua

`.github/workflows/dependency-scan.yml` (trabajo `dependency-scan`): en cada PR contra `main`, en cada push a
`main`, cada lunes 06:00 UTC y a demanda (`workflow_dispatch`). Usa el secreto opcional `NVD_API_KEY` y sube los
informes como artefacto `dependency-check-report`, también cuando falla. Las acciones están fijadas por SHA.
