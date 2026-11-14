# ADR-011: Publicación de la documentación de la API (oasdiff y GitHub Pages)

- **Estado**: Aceptado (feature 026)
- **Fecha**: 2026-11-13

## Contexto y problema

La feature 026 (`specs/026-public-api-docs`) publica el contrato de las 47 operaciones anónimas y de
cliente como un sitio estático con versiones inmutables `1.MENOR.PARCHE`, registro de cambios y
detención de la publicación ante cambios incompatibles sin reconocer (FR-001, FR-006–FR-012).
Necesita dos piezas nuevas: un comparador de contratos OpenAPI y un destino de despliegue. La
Constitución (III) exige un ADR para toda dependencia externa nueva.

## Alternativas consideradas

- **Comparador propio en Java**: decenas de reglas de compatibilidad (campos, parámetros, `enum`,
  `format`, límites, seguridad) que oasdiff ya mantiene y prueba. Descartado.
- **`openapi-diff` (OpenAPITools)**: no detecta varias reglas de estrechamiento y su soporte de
  OpenAPI 3.1 es parcial. Descartado.
- **Servir la documentación desde la API en producción**: lo prohíben la feature 020 y FR-005.
  Descartado.
- **Almacenamiento de objetos o un hosting de documentación externo**: cuenta, credenciales y secretos
  nuevos para un sitio estático pequeño. Descartado.
- **Generar y publicar el sitio desde CI con la verificación completa**: CI no ejecuta tests
  (ADR-008) y Testcontainers en CI es un cambio de alcance. Descartado.

## Decisión

1. **oasdiff** (`tufin/oasdiff`, etiqueta fija ≥ v1.15.0, la primera con soporte estable de OpenAPI
   3.1) ejecutado con **Testcontainers** desde código de test (`com.mangateca.api.apidocs.Oasdiff`).
   La etiqueta es una constante en el código; no entra en `pom.xml` ni en el artefacto de la API.
   Docker ya es requisito de la verificación (PostgreSQL con Testcontainers).
2. **GitHub Pages** del propio repositorio (público, sin coste), desplegado por
   `.github/workflows/api-docs.yml` con las acciones oficiales `configure-pages`,
   `upload-pages-artifact` y `deploy-pages`, **fijadas por SHA** como en `dependency-scan.yml`. El
   workflow solo copia versiones ya verificadas y versionadas en `docs/api/published/` y comprueba su
   `sha256` contra `index.json`; no compila ni ejecuta tests.
3. **La publicación es un paso del mantenedor** (`scripts/publish-api-docs.sh X.Y.Z`): ejecuta
   `./mvnw verify` y después `PublishApiDocsIT`, de modo que la verificación completa precede a cada
   versión sin cambiar la decisión de ADR-008 de que CI no ejecuta tests.
4. Permisos mínimos del workflow: `contents: read`, `pages: write`, `id-token: write`. Sin secretos.

## Consecuencias

- Publicar exige Docker local (PostgreSQL y oasdiff); la lectura del sitio no consume cuota de la
  API.
- La clasificación de «incompatible» combina el nivel `ERR` de oasdiff con las reglas que la spec
  exige y oasdiff no marca por defecto (retirar una operación deprecada, añadir seguridad a una
  anónima, añadir o cambiar un rol); `ApiCompatibilityIT` la prueba con fixtures (SC-005).
- Subir la etiqueta de oasdiff puede cambiar los IDs de regla o su nivel: se vuelve a fijar la lista
  con `oasdiff checks` y se ejecutan los fixtures.
- El mantenedor habilita Pages una sola vez con origen «GitHub Actions» (`docs/api-docs.md`).
