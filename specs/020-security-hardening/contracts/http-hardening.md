# Contrato HTTP: límite de peticiones, cabeceras, CORS y documentación

**Feature**: `020-security-hardening` | Complementa `docs/api/openapi.json` (que se regenera).

## 1. Rechazo por exceso de peticiones (FR-005, FR-023)

Cualquier petición sujeta a cuota (ver [data-model.md](../data-model.md) `Quota`) puede recibir:

```http
HTTP/1.1 429 Too Many Requests
Content-Type: application/problem+json
Retry-After: 37
X-Request-Id: 3f1c…
(+ cabeceras de la sección 2)

{
  "type": "about:blank",
  "title": "Too Many Requests",
  "status": 429,
  "detail": "Demasiadas peticiones. Vuelva a intentarlo más tarde.",
  "instance": "/api/v1/auth/login",
  "requestId": "3f1c…"
}
```

- `Retry-After`: entero ≥ 1, segundos hasta que el cliente recupera cuota.
- La petición **no** se ejecuta: no llega al controlador ni cuenta como inicio de sesión fallido.
- Un origen CORS permitido puede leer `Retry-After` (ya está en `Access-Control-Expose-Headers`).
- Una petición con token inválido cuya dirección agotó la cuota recibe 429 en lugar de 401.
- **OpenAPI**: un `OpenApiCustomizer` añade a **toda** operación bajo `/api/v1` la respuesta `429`
  con `ProblemDetail` y la cabecera `Retry-After` (`integer`, `minimum: 1`), sin sustituir un `429`
  ya declarado (p. ej. el bloqueo de `PUT /api/v1/users/me/password`).

No se exponen: dirección de red, cuenta, cuota restante ni cabeceras `X-RateLimit-*`.

## 2. Cabeceras de seguridad (FR-009, FR-010, FR-012)

En **toda** respuesta de las cinco cadenas de seguridad (principal, `/actuator/prometheus`,
autenticación, catálogo público y disponibilidad de stock; API, actuator, documentación, errores
401, 403, 404, 405 y 429):

| Cabecera                   | Valor                                                     |
|----------------------------|-----------------------------------------------------------|
| `X-Content-Type-Options`   | `nosniff`                                                 |
| `X-Frame-Options`          | `DENY`                                                    |
| `Referrer-Policy`          | `no-referrer`                                             |
| `Content-Security-Policy`  | `default-src 'none'; frame-ancestors 'none'` (salvo documentación) |
| `Permissions-Policy`       | `camera=(), microphone=(), geolocation=()`                |
| `Cache-Control`            | `no-cache, no-store, max-age=0, must-revalidate`          |
| `Pragma`                   | `no-cache`                                                |
| `Expires`                  | `0`                                                       |
| `Strict-Transport-Security`| `max-age=31536000 ; includeSubDomains` — solo si la petición es segura (TLS directo o `X-Forwarded-Proto: https` de un proxy de confianza) |

Documentación (`/swagger-ui.html`, `/swagger-ui/**`, `/v3/api-docs/**`), solo en `dev` y `test`
(FR-011): mismas cabeceras salvo

```text
Content-Security-Policy: default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'self'; font-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'
```

## 3. Documentación en producción (FR-011a)

Sin perfil `dev` ni `test`:

| Petición                              | Respuesta |
|---------------------------------------|-----------|
| `GET /v3/api-docs`, `/v3/api-docs/**` | 404 Problem Details |
| `GET /swagger-ui.html`, `/swagger-ui/**` | 404 Problem Details |

También sin token: las rutas siguen en `permitAll`, así que responden como una ruta pública
inexistente (404), no como una protegida (401).

## 4. CORS (FR-013 a FR-016)

Comportamiento en ejecución sin cambios. Arranque:

| Entorno               | `mangateca.cors.allowed-origins` | Resultado |
|-----------------------|----------------------------------|-----------|
| producción (por defecto) | vacío                         | no arranca: `La propiedad mangateca.cors.allowed-origins está vacía: producción exige al menos un origen https (MANGATECA_CORS_ALLOWED_ORIGINS).` |
| producción            | contiene `http://x`              | no arranca: `Origen no permitido en producción en mangateca.cors.allowed-origins: 'http://x'. Producción solo admite orígenes https.` |
| producción            | `https://tienda.mangateca.com`   | arranca; ese origen con credenciales → aceptado; otro → 403 Problem Details |
| `dev` / `test`        | vacío, `http` o `https`          | como hoy (formato validado, nunca `*`) |
| cualquiera            | `*`, con ruta o barra final      | no arranca (validación existente) |

## 5. Configuración (FR-002, FR-004)

| Propiedad / variable                                   | Defecto | Uso |
|--------------------------------------------------------|---------|-----|
| `MANGATECA_RATE_LIMIT_AUTH_REQUESTS_PER_MINUTE`        | `10`    | cuota `AUTH` por dirección |
| `MANGATECA_RATE_LIMIT_GENERAL_REQUESTS_PER_MINUTE`     | `120`   | cuota `GENERAL` por cuenta o dirección |
| `SERVER_FORWARD_HEADERS_STRATEGY`                      | `none`  | `native` solo detrás de un proxy de confianza |
| `SERVER_TOMCAT_REMOTEIP_INTERNAL_PROXIES`              | (Tomcat) | regex con las direcciones del proxy; obligatoria con `native` |

## 6. Observabilidad (FR-008, FR-008a)

- Métrica: `mangateca_rate_limit_rejections_total{quota="auth"|"general"}` en `/actuator/prometheus`.
- Log (`com.mangateca.api.ratelimit`, `INFO`), una vez por transición atendido → rechazado:

```json
{"log.level":"INFO","log.logger":"com.mangateca.api.ratelimit","message":"Cuota de peticiones agotada","rate_limit.quota":"auth","url.path":"/api/v1/auth/login","requestId":"3f1c…"}
```

Sin dirección, cuenta, token, query string ni cuerpo.
