# Contrato: documento OpenAPI versionado

Decisión: [research.md](../research.md) R10. Esta feature no añade ni cambia operaciones; define las
reglas que debe cumplir el documento y cómo se controla.

## Artefacto

- Ruta: `docs/api/openapi.json` (OpenAPI 3, JSON con claves ordenadas e indentado).
- Fuente: `GET /v3/api-docs` de la aplicación (ruta sin cambios, FR-024).
- Formato determinista: `springdoc.writer-with-order-by-keys=true` y
  `springdoc.writer-with-default-pretty-printer=true` en `application.yaml`.

## Control de desviación (FR-020, SC-009)

`OpenApiContractIT` forma parte de `./mvnw verify`:

| Situación | Resultado |
|-----------|-----------|
| Documento publicado = copia versionada (comparación de árboles JSON) | Pasa |
| Difieren | Falla y nombra el primer puntero JSON distinto y el comando de regeneración |
| `-Dmangateca.openapi.update=true` | Reescribe `docs/api/openapi.json` y pasa |

Regenerar:

```bash
./mvnw test -Dtest=OpenApiContractIT -Dmangateca.openapi.update=true
```

## Reglas auditadas sobre cada operación bajo `/api/v1` (FR-021–FR-023)

| Regla | Comprobación |
|-------|--------------|
| Respuesta de éxito | Al menos una respuesta 2xx |
| Errores | Al menos una 4xx; toda 4xx tiene contenido `application/problem+json` |
| Seguridad anónima | Exactamente estas operaciones declaran `security: []` |
| Seguridad con token | El resto hereda el requisito global `bearerAuth` |
| Validación | Los esquemas de petición conservan las restricciones de Bean Validation que springdoc deriva (`required`, `minLength`/`maxLength`, `minimum`/`maximum`, `pattern`, `format`) |

Operaciones anónimas esperadas (las rutas que abren hoy las cadenas de seguridad de `identity`,
`catalog` e `inventory`):

```text
POST /api/v1/auth/register | /login | /refresh | /logout
GET  /api/v1/products, /api/v1/products/{id}
GET  /api/v1/series, /api/v1/series/{id}, /api/v1/series/{id}/volumes
GET  /api/v1/genres, /api/v1/authors, /api/v1/publishers
GET  /api/v1/stock-availabilities
```

Los huecos que encuentre la auditoría se corrigen solo con anotaciones (`@SecurityRequirements`
vacío, `@ApiResponse` con `ProblemDetail`) y sin cambiar comportamiento.
