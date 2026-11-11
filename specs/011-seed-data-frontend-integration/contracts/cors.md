# Contrato: política CORS

Decisión: [research.md](../research.md) R11. Implementación: `SecurityConfiguration.corsFilter`.

| Elemento | Antes | Después | Requisito |
|----------|-------|---------|-----------|
| Orígenes permitidos | `mangateca.cors.allowed-origins` (dev: `http://localhost:5173`); `*` rechazado al arrancar | Sin cambios | FR-027 |
| Credenciales | `Access-Control-Allow-Credentials: true` | Sin cambios | FR-028 |
| Métodos | `GET, POST, PUT, PATCH, DELETE` | Sin cambios | — |
| Cabeceras de petición | `Authorization, Content-Type` | Sin cambios | — |
| Cabeceras expuestas | ninguna | `Access-Control-Expose-Headers: Location, Retry-After` | FR-025 |
| Reutilización del *preflight* | sin `Access-Control-Max-Age` | `Access-Control-Max-Age: 3600` | FR-026 |

## Comportamiento observable

| Petición | Respuesta esperada |
|----------|--------------------|
| `OPTIONS` con `Origin` permitido y `Access-Control-Request-Method: POST` | 200; `Allow-Origin` = origen, `Allow-Credentials: true`, `Max-Age: 3600` |
| Petición real con `Origin` permitido | incluye `Access-Control-Expose-Headers` con `Location` y `Retry-After` |
| `POST` que crea un recurso desde un origen permitido | `Location` legible por el navegador (US4-1) |
| `PUT /api/v1/users/me/password` con la cuenta bloqueada temporalmente, desde un origen permitido | 429 con `Retry-After` legible por el navegador (US4-2). El login bloqueado responde 401 idéntico a credenciales inválidas, sin `Retry-After` |
| Cualquier petición con `Origin` no permitido | 403 Problem Details sin `Access-Control-Allow-Origin` (sin cambios, US4-4) |
| `POST /api/v1/auth/refresh` con cookie y origen permitido | 200 (sin cambios, US4-5) |

Los casos sin cambios ya los cubre `CorsIT`, que se amplía con las dos filas nuevas.
