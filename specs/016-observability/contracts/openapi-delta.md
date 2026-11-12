# Contrato: cambios en OpenAPI (`docs/api/openapi.json`)

Decisión: [research.md](../research.md) R16. Implementación: `OpenApiCustomizer` en
`OpenApiConfiguration`. Verificación: `OpenApiContractIT` (detecta la desviación respecto al archivo
versionado).

## Componentes añadidos

```json
"components": {
  "parameters": {
    "RequestId": {
      "name": "X-Request-Id", "in": "header", "required": false,
      "description": "Identificador de correlación opcional. Se reutiliza si es válido; si no, se genera uno.",
      "schema": {"type": "string", "pattern": "^[A-Za-z0-9._-]{1,64}$", "maxLength": 64}
    }
  },
  "headers": {
    "RequestId": {
      "description": "Identificador de correlación de la petición; presente en todas las respuestas.",
      "schema": {"type": "string", "maxLength": 64}
    }
  }
}
```

## Cambios por operación

- Cada operación bajo `/api/v1/**`: `parameters` += `{"$ref": "#/components/parameters/RequestId"}`.
- Cada respuesta de cada operación: `headers.X-Request-Id` = `{"$ref": "#/components/headers/RequestId"}`.

## Esquema de error

`ProblemDetail.properties` += `"requestId": {"type": "string", "maxLength": 64}`.

## Sin cambios

Rutas, métodos, códigos de estado y esquemas de éxito. Los endpoints de Actuator no forman parte del
contrato OpenAPI (como hoy).
