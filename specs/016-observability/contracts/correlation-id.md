# Contrato: identificador de correlación

Decisión: [research.md](../research.md) R2, R3, R5, R7 y R16. Implementación: `platform.observability`.

## Cabecera

| Elemento | Valor |
|---|---|
| Nombre | `X-Request-Id` (petición y respuesta) |
| Formato aceptado | `^[A-Za-z0-9._-]{1,64}$` |
| Formato generado | UUID v4 en minúsculas, p. ej. `3f2b8c1e-7a4d-4e9b-9c11-0d5e6f7a8b9c` |
| Presencia en la respuesta | **Siempre**, en todas las respuestas, incluidas 4xx/5xx, 401/403 de seguridad, 403 de CORS y 404 |
| CORS | En `Access-Control-Allow-Headers` (el cliente puede enviarla) y en `Access-Control-Expose-Headers` (puede leerla) |

## Comportamiento observable

| Petición | Respuesta esperada | Requisito |
|---|---|---|
| Sin `X-Request-Id` | `X-Request-Id` con un UUID nuevo | FR-001, US1-1 |
| `X-Request-Id: abc-123_x.y` | `X-Request-Id: abc-123_x.y` | FR-001, US1-2 |
| `X-Request-Id` de 65 caracteres válidos | UUID nuevo; petición procesada con normalidad | FR-002, US1-3 |
| `X-Request-Id` con espacio, `\r`, `\n`, `/`, `%` o no ASCII | UUID nuevo; petición procesada con normalidad | FR-002, Edge Cases |
| `X-Request-Id` vacío | UUID nuevo | FR-002 |
| Petición que termina en error (cualquier origen) | Cuerpo *Problem Details* con `"requestId"` igual a la cabecera | FR-004, US1-4 |
| Petición sin token a un endpoint protegido | 401 *Problem Details* con `requestId` y cabecera | FR-003, Edge Cases |
| Petición desde un origen CORS no permitido | 403 *Problem Details* con `requestId` y cabecera | FR-003, Edge Cases |
| Cuerpo JSON malformado | 400 *Problem Details* con `requestId` y cabecera | FR-003, Edge Cases |
| Excepción en un filtro del contenedor (*error dispatch*) | 500 *Problem Details* con el `requestId` de la petición original | FR-003, FR-004 |
| Petición desde un origen permitido | `Access-Control-Expose-Headers` incluye `X-Request-Id` | FR-010, US1-6 |

## *Problem Details*

Propiedad de extensión añadida a **todos** los cuerpos `application/problem+json`:

```json
{
  "type": "about:blank",
  "title": "Not Found",
  "status": 404,
  "detail": "Recurso no encontrado.",
  "instance": "/api/v1/products/…",
  "requestId": "3f2b8c1e-7a4d-4e9b-9c11-0d5e6f7a8b9c"
}
```

Las demás propiedades no cambian (`errors` sigue igual en los 400 de validación).

## Logs

| Situación | Campo `requestId` en la línea |
|---|---|
| Cualquier línea durante la petición | el de la petición (FR-005) |
| Oyente `@ApplicationModuleListener` disparado por la petición | el de la petición (FR-006, US1-5) |
| Ejecución de un `@Scheduled` | uno nuevo por ejecución (FR-007) |
| Oyente disparado desde un `@Scheduled` | el de esa ejecución (FR-007) |
| Oyente reprocesado al reiniciar | uno nuevo; el original no se persiste (limitación, R5) |

Línea de acceso (logger `com.mangateca.api.access`, INFO), una por petición, salvo `/actuator/**`:

```json
{"@timestamp":"…","log.level":"INFO","log.logger":"com.mangateca.api.access","message":"GET /api/v1/products/{id} 200",
 "http":{"method":"GET","route":"/api/v1/products/{id}","status":200},"duration_ms":12,
 "requestId":"3f2b8c1e-…","userId":"…"}
```

`http.route` = plantilla de ruta, o `UNKNOWN` si no hubo coincidencia. Nunca contiene la query string
(FR-009). La forma exacta del anidamiento JSON depende del formateador ECS; los nombres de clave son
contrato.
