# Quickstart: validar la documentación pública de la API

**Feature**: `026-public-api-docs`

## Requisitos

- Java 25, Docker en marcha (Testcontainers: PostgreSQL 18 y `tufin/oasdiff`).
- Árbol de trabajo limpio para publicar.

## 1. Verificación habitual (US5, SC-002–SC-005, SC-007)

```bash
./mvnw verify
```

Esperado: pasan, además de los tests existentes, `OpenApiContractIT`, `PublicContractTests`,
`ApiExamplesSchemaTests`, `ApiExamplesSeedIT`, `WalkthroughsIT`, `ApiCompatibilityIT` y
`PublishedVersionsTests`; `SeedDataIT` sigue pasando.

Pruebas de detección (deshacer después de cada una; mensajes en
[contracts/maintainer-commands.md](contracts/maintainer-commands.md)):

| Cambio introducido | Debe fallar |
|--------------------|-------------|
| Cambiar el nombre de un campo de `ProductResponse` sin regenerar | `OpenApiContractIT` (FR-025) |
| Poner `"quantity": "dos"` en el ejemplo de `addCartItem` | `ApiExamplesSchemaTests` (FR-026) |
| Borrar el ejemplo `404` de `getProduct` | `PublicContractTests` (FR-027) |
| Poner un correo `@gmail.com` en un ejemplo | `PublicContractTests` (FR-028) |
| Cambiar un `productId` de ejemplo por `5eed0000-0005-4000-8000-999999999999` | `ApiExamplesSeedIT` (FR-029) |
| Cambiar el total en el ejemplo de `placeOrder` del recorrido `carrito-y-compra` | `WalkthroughsIT` (FR-030) |
| Quitar el `@SecurityRequirement` con rol de `CartController` y regenerar | `PublicContractTests`: `addCartItem: sin rol requerido` (FR-014) |
| Editar `docs/api/published/1.0.0/openapi.json` | `PublishedVersionsTests` (FR-008) |

**Resultado de las pruebas de detección (T049, 2026-11-13)**: cada cambio hizo fallar el test indicado y se deshizo después.
Las filas que cambian un ejemplo o un controlador exigen regenerar antes el contrato
(`./mvnw test -Dtest=OpenApiContractIT -Dmangateca.openapi.update=true`), porque esos tests leen `docs/api/openapi.json`.
Filas 1–7: fallan como se indica. La fila de `published/1.0.0` se comprueba en T056 (aún no existe la versión).

## 2. Publicar la primera versión (US1, US4 escenario 4)

```bash
scripts/publish-api-docs.sh 1.0.0
git status   # docs/api/published/1.0.0/, docs/api/admin/1.0.0/, docs/api/published/index.json
```

Esperado: `changelog.md` dice "Versión inicial"; `published/1.0.0/openapi.json` tiene
`info.version = 1.0.0`, 47 operaciones, ninguna `/api/v1/admin/**`; `admin/1.0.0/openapi.json` tiene
44 operaciones. `scripts/publish-api-docs.sh 1.0.0` otra vez → "La versión 1.0.0 ya está publicada".
`scripts/publish-api-docs.sh 0.0.1-SNAPSHOT` → versión inválida.

## 3. Ver el sitio en local (US1, SC-006)

Antes de publicar, hacer una publicación de prueba en un directorio temporal y ensamblar el sitio desde
ella como el workflow (ver `docs/api-docs.md`), bajo la misma base que GitHub Pages:

```bash
OUT=$(mktemp -d)
./mvnw -B test -Dtest=PublishApiDocsIT -Dmangateca.apidocs.publish=1.0.0 -Dmangateca.apidocs.output="$OUT"
# ensamblar en "$OUT/site/mangateca-backend/" (páginas + published/ + swagger-ui/)
python3 -m http.server -d "$OUT/site" 8000
```

- `http://localhost:8000/mangateca-backend/` → índice con `1.0.0` vigente.
- "Ver" → Swagger UI con 13 áreas descritas, guía y recorridos arriba, ejemplos por respuesta, sin
  botón "Try it out".
- `http://localhost:8000/mangateca-backend/version.html?v=9.9.9` → "La versión 9.9.9 no está publicada"
  + lista.
- `http://localhost:8000/mangateca-backend/404.html` → "Esta página no existe." con estilos, enlaces y
  lista (el servidor local no sirve `404.html` en rutas inexistentes; la ruta anidada se comprueba en
  la dirección real tras el despliegue).
- Buscar `admin` en el visor y en `1.0.0/openapi.json` → sin resultados.
- `docs/api/` no cambió (`git status`).

## 4. Segunda versión e incompatibilidades (US4, SC-005, SC-008)

En una rama de prueba:

1. Añadir una operación pública y eliminar un campo de una respuesta pública; regenerar el contrato
   y los ejemplos.
2. `scripts/publish-api-docs.sh 1.1.0` → falla listando el campo eliminado como incompatible.
3. Añadir la línea a `docs/api/acknowledgements/1.1.0.md` con el motivo y repetir → publica;
   `changelog.md` lista la operación en "Añadido" y el campo en "Incompatible (reconocido)".
4. Comprobar que `published/1.0.0/` no cambió (`git diff --stat`).

## 5. Integrador nuevo (US3, SC-001)

Con la API en local (`./mvnw spring-boot:run`, perfil `dev` con la semilla), una persona que no
conoce la API sigue solo el sitio publicado: registro, inicio de sesión, búsqueda de un producto,
compra con pago simulado y consulta de la orden. Objetivo: < 30 min sin ayuda; la orden queda en el
estado que muestra la guía.

## 6. Producción intacta (FR-005)

`ApiDocsProductionIT` (feature 020) sigue pasando: con la configuración de producción `/v3/api-docs`
y `/swagger-ui` no se sirven.

## Registro de verificación previa a publicar (2026-11-13)

- **T053 (publicación de prueba)**: `published/1.0.0/openapi.json` con `info.version` 1.0.0, 47 operaciones y ninguna ruta
  `/admin`; `admin/1.0.0/openapi.json` con 44; `changelog.md` «Versión inicial»; `index.json` con tres hashes;
  `docs/api/` sin cambios. Sitio ensamblado fuera del repositorio bajo `/mangateca-backend/`: `index.json`, `1.0.0/openapi.json`,
  `swagger-ui` y `404.html` responden 200 y una versión inexistente (`9.9.9/openapi.json`) 404. Comprobado en el código
  del sitio: `supportedSubmitMethods: []` y `tryItOutEnabled: false` (sin «Try it out»); `404.html` usa rutas absolutas
  `/mangateca-backend/…` (estilos y enlaces a cualquier profundidad). El contrato publicado tiene 13 etiquetas y la guía
  con «Recorridos»; «admin» solo aparece como nombre de rol en el texto, no como operación. **No verificado**: el
  renderizado en un navegador (índice, «Ver», aviso de versión inexistente), por falta de navegador en este entorno.
- **T054 (apoyo automatizado)**: `WalkthroughsIT` ejecuta contra la API con la semilla los cinco recorridos a partir de
  los ejemplos publicados (registro e inicio de sesión, catálogo, carrito y compra con pago simulado hasta `getMyOrder`,
  reseñas, lista de deseos y avisos). **Pendiente**: la medición humana de SC-001 (< 30 min, persona nueva usando solo el sitio).

