# Documentación pública de la API

Sitio: <https://benquiro.github.io/mangateca-backend/> (GitHub Pages, origen «GitHub Actions»). Muestra la versión
vigente y las anteriores en Swagger UI (sin «Try it out»), con guía, recorridos, ejemplos y registro de cambios.

## Activación única de Pages

En el repositorio: *Settings → Pages → Build and deployment → Source: GitHub Actions*. Después, cada push a `main` que
toque `docs/api/published/**` o `docs/api/site/**` ejecuta el workflow `api-docs`.

## Qué hay en el repositorio

| Ruta | Contenido |
|------|-----------|
| `docs/api/openapi.json` | Contrato completo versionado (`OpenApiContractIT` falla si se desvía) |
| `docs/api/published/<v>/` | Versión publicada e inmutable: `openapi.json`, `changelog.md`, `changelog.html` |
| `docs/api/published/index.json` | Versión vigente, lista de versiones y hashes |
| `docs/api/admin/<v>/openapi.json` | Contrato de administración (no se publica en el sitio) |
| `docs/api/acknowledgements/<v>.md` | Reconocimiento de cambios incompatibles de esa versión |
| `docs/api/site/` | Páginas estáticas del sitio |
| `src/main/resources/openapi/` | `guide.md`, `walkthroughs.json` y `examples/*.json` |

## Regenerar el contrato

Tras cambiar la API, sus descripciones, ejemplos, la guía o los recorridos:

```bash
./mvnw test -Dtest=OpenApiContractIT -Dmangateca.openapi.update=true
```

Los tests de ejemplos (`ApiExamplesSchemaTests`, `ApiExamplesSeedIT`, `WalkthroughsIT`, `PublicContractTests`) leen
`docs/api/openapi.json`: regenerar antes de ejecutarlos.

## Alinear ejemplos con la semilla

Los ejemplos usan IDs `5eed0000-…` (semilla) y `ea000000-…` (creados durante un recorrido). Si cambia la semilla,
actualizar `examples/` y `walkthroughs.json`; ver [`seed-data.md`](seed-data.md).

## Roles y deprecación

- Roles: cada operación declara `@SecurityRequirement(name = "bearerAuth", scopes = "CUSTOMER")` (o `ADMIN`); las
  anónimas no llevan requisito.
- Deprecación: `deprecated = true` más extensiones `x-deprecated-since` y `x-replaced-by` (un `operationId` vigente);
  la descripción debe mencionar la alternativa.

## Publicar una versión

```bash
scripts/publish-api-docs.sh X.Y.Z     # 1.MENOR.PARCHE; árbol limpio
```

Ejecuta `./mvnw verify` y `PublishApiDocsIT`, y deja los archivos nuevos en `docs/api/` para el commit. Si hay
versión previa se compara con ella (oasdiff, requiere Docker): los cambios incompatibles sin reconocer detienen la
publicación; se reconocen en `docs/api/acknowledgements/<v>.md`. Una versión ya publicada no se puede republicar.

Publicación de prueba, sin tocar `docs/api/`:

```bash
OUT=$(mktemp -d)
./mvnw -B test -Dtest=PublishApiDocsIT -Dmangateca.apidocs.publish=1.0.0 -Dmangateca.apidocs.output="$OUT"
```

## Ver el sitio en local

Ensamblar como el workflow, bajo la misma base que Pages (`/mangateca-backend/`):

```bash
SITE=$(mktemp -d)/site/mangateca-backend; mkdir -p "$SITE/swagger-ui"
cp -R docs/api/site/. "$SITE/"; cp -R "$OUT/published/." "$SITE/"      # $OUT: ver arriba
# swagger-ui.css y swagger-ui-bundle.js del webjar swagger-ui → "$SITE/swagger-ui/"
python3 -m http.server -d "$(dirname "$SITE")" 8000                    # http://localhost:8000/mangateca-backend/
```

El servidor local no sirve `404.html` en rutas inexistentes; eso se comprueba tras el despliegue.

## Comprobación tras el merge a `main`

1. El workflow `api-docs` termina en verde.
2. Abrir <https://benquiro.github.io/mangateca-backend/>: índice con la versión vigente.
3. «Ver» de la vigente carga Swagger UI.
4. Una versión inexistente muestra el aviso del sitio.
5. Una ruta inexistente anidada como `/mangateca-backend/a/b/c` muestra `404.html` con estilos y enlaces.
