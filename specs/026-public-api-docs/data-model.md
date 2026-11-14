# Data Model: Documentación pública de la API

**Feature**: `026-public-api-docs` | **Fecha**: 2026-11-13

Sin tablas, migraciones ni cambios en la semilla (research R13). El "modelo" son archivos fuente
versionados en el repositorio y los artefactos que produce la publicación.

## 1. Archivo de ejemplos por área

**Ruta**: `src/main/resources/openapi/examples/<area>.json` (`auth`, `profile`, `addresses`,
`classifications`, `products`, `series`, `stock-availability`, `cart`, `orders`, `reviews`,
`my-reviews`, `wishlist`, `restock-alerts`) y `common.json`.

```json
{
  "addCartItem": {
    "request": {
      "anadir-berserk-1": { "summary": "Añadir 2 unidades de Berserk 1", "value": { "productId": "5eed0000-0005-…", "quantity": 2 } }
    },
    "parameters": {},
    "responses": {
      "200": { "anadir-berserk-1": { "summary": "Carrito con la línea añadida", "value": { "…": "…" } } },
      "404": { "producto-inexistente": { "summary": "…", "value": { "type": "urn:mangateca:problem:…", "status": 404, "…": "…" } } },
      "409": { "sin-stock": { "summary": "…", "value": { "…": "…" } } }
    }
  }
}
```

| Campo | Regla |
|-------|-------|
| clave raíz | `operationId` existente en el contrato; uno por operación |
| `request` | obligatorio si la operación tiene `requestBody` (FR-015) |
| `parameters.<nombre>` | obligatorio para filtros, orden y paginación de listados (FR-020) |
| `responses.<2xx>` | obligatorio para la respuesta de éxito con cuerpo (FR-015) |
| `responses.<4xx/5xx>` | obligatorio por cada error declarado salvo los cubiertos por `common.json` (FR-016) |
| nombre de ejemplo | kebab-case; el mismo nombre en `request` y su respuesta indica correspondencia (FR-017) |
| `value` | cumple el esquema (FR-026); valores fijos (FR-019) |

**`common.json`** → `components.examples`: `unauthorized` (401 sin token o token inválido),
`forbidden-role` (403 rol insuficiente), `too-many-requests` (429), `payment-unavailable` (503). El
customizer referencia el común en cada respuesta con ese código sin ejemplo propio.

**Valores permitidos** (FR-018, FR-028, FR-029):

| Dato | Forma |
|------|-------|
| ID de la semilla | `5eed0000-EEEE-4000-8000-NNNNNNNNNNNN`, debe existir en la semilla |
| ID creado por el ejemplo | `ea000000-EEEE-4000-8000-NNNNNNNNNNNN` (mismo `EEEE` que la semilla); nunca en la semilla |
| Correo | cuentas de la semilla (`mangateca.com`, `example.com`); cuentas nuevas del ejemplo de registro solo `*.example` o `*.test` |
| Contraseña | `Mangateca2026!` (semilla) o una de ejemplo para registro |
| Token de acceso / renovación | `<token-de-acceso>`, `<token-de-renovación>` |
| Token de pago | `tok_demo_aprobado`, `tok_declined` |
| Fecha y hora | ISO-8601 fija (`2026-11-01T10:15:00Z`) |

## 2. Recorridos guiados

**Ruta**: `src/main/resources/openapi/walkthroughs.json`

```json
[
  {
    "id": "carrito-y-compra",
    "title": "Del carrito a una orden pagada",
    "description": "…",
    "steps": [
      { "operationId": "login", "example": "cliente-lucia", "status": 200, "as": "anonymous",
        "capture": { "accessToken": "/accessToken" } },
      { "operationId": "addCartItem", "example": "anadir-berserk-1", "status": 200, "as": "accessToken" },
      { "operationId": "placeOrder", "example": "checkout-lucia", "status": 201, "as": "accessToken",
        "capture": { "orderId": "/id" } },
      { "operationId": "payOrder", "example": "pago-aprobado", "status": 200, "as": "accessToken" },
      { "operationId": "getMyOrder", "example": "orden-pagada", "status": 200, "as": "accessToken" }
    ]
  }
]
```

| Campo | Regla |
|-------|-------|
| `id` | único, kebab-case; aparece en los mensajes de fallo (FR-030) |
| `steps[].operationId` + `example` | deben existir en los ejemplos (§1); se usa `request`/`parameters` con ese nombre y se compara con `responses.<status>` con ese nombre |
| `status` | código esperado |
| `as` | `anonymous` o el nombre de una captura que contiene un token de acceso |
| `capture` | `nombre → puntero JSON` en la respuesta; el valor del ejemplo se sustituye por el real en los pasos siguientes |

**Recorridos obligatorios** (FR-022): `registro-e-inicio-de-sesion`, `explorar-catalogo`,
`carrito-y-compra`, `resenas`, `lista-de-deseos-y-alertas`.

**Comparación** (research R7): estado igual; respuesta válida según su esquema; valores iguales salvo
`date-time`/`date` y capturados; todo valor sustituido debe venir de un paso anterior.

## 3. Guía

**Ruta**: `src/main/resources/openapi/guide.md` (Markdown, español). El customizer compone
`info.description` = guía + sección "Recorridos" generada desde §2 (título, descripción y, por paso,
operación, petición y respuesta de ejemplo). Contenido mínimo: research R12 (FR-021).

## 4. Versión publicada

```text
docs/api/
├── openapi.json                         # contrato generado completo (feature 011, sin cambios de rol)
├── published/
│   ├── index.json                       # índice de versiones (§5)
│   └── <X.Y.Z>/
│       ├── openapi.json                 # contrato público (proyección, info.version = X.Y.Z)
│       ├── changelog.md
│       └── changelog.html
├── admin/
│   └── <X.Y.Z>/openapi.json             # documento de administración; no se publica
├── acknowledgements/
│   └── <X.Y.Z>.md                       # cambios incompatibles reconocidos (opcional)
└── site/                                # páginas estáticas: index.html, version.html, 404.html, site.css, site.js
```

| Regla | Origen |
|-------|--------|
| `X.Y.Z` con `X = 1`; mayor que la última publicada; sin sufijos | FR-007 |
| Una carpeta publicada no cambia después de publicarse (hash en `index.json`) | FR-008 |
| Contrato público: `/api/v1/**` sin `/api/v1/admin/**`, sin sondas/actuator, componentes podados, sin `servers` | FR-013, FR-023, FR-024 |
| Documento de administración: solo `/api/v1/admin/**`, mismo `X.Y.Z` | FR-013 |

**Estados de una versión**: `vigente` (la mayor publicada) o `anterior`. Publicar una nueva cambia la
anterior vigente a `anterior` solo en `index.json`; sus archivos no cambian.

## 5. Índice de versiones

**Ruta**: `docs/api/published/index.json`

```json
{
  "current": "1.0.0",
  "versions": [
    {
      "version": "1.0.0",
      "publishedOn": "2026-11-20",
      "openapiSha256": "…",
      "changelogSha256": "…",
      "changelogHtmlSha256": "…",
      "initial": true,
      "acknowledgedIncompatibilities": 0
    }
  ]
}
```

Orden descendente por versión. `current` = primera de la lista. Los tres archivos de cada versión
(`openapi.json`, `changelog.md`, `changelog.html`) tienen hash; `sha256sum -c` en el workflow y
`PublishedVersionsTests` lo comprueban.

## 5b. Rol requerido por operación

Toda operación no anónima **del contrato público** (33) declara su rol en el requisito de seguridad
(OpenAPI 3.1 admite nombres de rol para esquemas que no son `oauth2`/`openIdConnect`). Las de
administración siguen heredando `bearerAuth` sin rol (no se publican; FR-010 solo compara el público):

```json
"security": [ { "bearerAuth": ["CUSTOMER"] }, { "bearerAuth": ["ADMIN"] } ]
```

| Regla | Origen |
|-------|--------|
| Cada elemento del array es una alternativa; un rol por elemento | R15 |
| Roles válidos: `CUSTOMER`, `ADMIN` | constitución V |
| Las anónimas conservan `security: []` | feature 011 |
| Añadir o cambiar un rol de una operación existente es incompatible | FR-010 |

## 6. Registro de cambios

Generado desde `oasdiff changelog --format json` (research R9).

| Sección | Contenido |
|---------|-----------|
| Versión inicial | solo en la primera versión; sin comparación |
| Añadido | operaciones, parámetros, campos o respuestas nuevas |
| Modificado | cambios compatibles en operaciones existentes (parámetros o campos opcionales nuevos, límites ampliados, valores añadidos) |
| Deprecado | operaciones con `deprecated`, `x-deprecated-since`, `x-replaced-by` |
| Retirado | operaciones retiradas (siempre incompatibles, FR-012) |
| Incompatible (reconocido) | cambios incompatibles con su línea de `acknowledgements/X.Y.Z.md` y el motivo |

## 7. Archivo de reconocimiento

**Ruta**: `docs/api/acknowledgements/<X.Y.Z>.md`. Una línea por cambio incompatible aceptado, en el
formato de `--err-ignore` de oasdiff, seguida del motivo:

```text
- GET /api/v1/products removed the optional property 'subtitle' from the response — motivo: campo nunca poblado; acordado con frontend.
```

Una línea que no corresponde a ningún cambio detectado hace fallar la publicación (evita
reconocimientos obsoletos).

## 8. Operación deprecada

```json
"deprecated": true,
"x-deprecated-since": "1.2.0",
"x-replaced-by": "listMyOrders"
```

`x-deprecated-since` es una versión publicada o la que se está publicando; `x-replaced-by` es un
`operationId` del contrato público. La descripción de la operación indica la alternativa (FR-012).
