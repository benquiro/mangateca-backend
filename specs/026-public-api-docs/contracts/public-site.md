# Contrato: sitio público de documentación

**Base**: `https://benquiro.github.io/mangateca-backend/` (GitHub Pages, research R1). Estático, sin
cuenta, sin cookies, independiente de la API.

## Rutas

| Ruta | Contenido | Requisito |
|------|-----------|-----------|
| `/` (`index.html`) | Índice de versiones: identificador, fecha, marca "vigente", enlaces "Ver", "Descargar OpenAPI" y "Cambios" | FR-003, SC-006 |
| `/version.html?v=X.Y.Z` | Swagger UI con el contrato de esa versión; guía y recorridos en la cabecera (`info.description`); sin "Try it out" | FR-001, FR-002, FR-014–FR-022 |
| `/version.html` sin `v` | Redirige a la versión vigente | SC-006 |
| `/version.html?v=<no publicada>` | "La versión `<v>` no está publicada." + lista de versiones publicadas | FR-004 |
| `/X.Y.Z/openapi.json` | Contrato público descargable (OpenAPI 3.1, JSON) | FR-002 |
| `/X.Y.Z/changelog.html` | Registro de cambios de la versión | FR-009 |
| `/X.Y.Z/changelog.md` | Mismo registro en Markdown | FR-009 |
| `/index.json` | Índice de versiones (data-model §5) | FR-003 |
| cualquier otra ruta | `404.html`: "Esta página no existe." + lista de versiones publicadas; enlaces y recursos con rutas absolutas (`/mangateca-backend/…`) porque se sirve en cualquier profundidad | FR-004 |
| `/swagger-ui/…` | Recursos de Swagger UI 5.34.1 (webjar) | research R2 |

Pasos hasta cualquier versión (SC-006): 1) abrir `/`; 2) pulsar "Ver" de la versión.

## Garantías

- Ninguna ruta `/api/v1/admin/**` ni esquema exclusivo de administración en ningún contrato
  publicado (FR-013, SC-007).
- Sin `servers`, direcciones internas, rutas de archivos ni variables de entorno (FR-024).
- Los archivos de `/X.Y.Z/` no cambian después de publicarse (FR-008); `index.json` es lo único que
  cambia al publicar una versión nueva.
- La API de producción no cambia: `/v3/api-docs` y `/swagger-ui` siguen desactivados (FR-005).
