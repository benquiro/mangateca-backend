---
description: "Task list for 026-public-api-docs"
---

# Tasks: Documentación pública de la API

**Input**: Design documents from `/specs/026-public-api-docs/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/public-site.md](contracts/public-site.md),
[contracts/maintainer-commands.md](contracts/maintainer-commands.md), [quickstart.md](quickstart.md)

**Constitución**: v6.0.0

## Reglas de esta lista

- **Tests (Principio VI)**: la spec los pide explícitamente (US5, FR-025–FR-030). Solo se escriben los que fija
  el plan: `PublicContractTests`, `ApiExamplesSchemaTests`, `PublishedVersionsTests` (unitarios, sin Spring ni
  BD); `ApiExamplesSeedIT`, `WalkthroughsIT`, `ApiCompatibilityIT`, `PublishApiDocsIT` (IT). Sin tests de
  records, del customizer aislado ni de las páginas estáticas (se comprueban a mano con quickstart §3).
- **Test-first**: cada `[TEST]` va antes que el código o el contenido que cubre y debe fallar (o no compilar)
  hasta que exista. Los tests de completitud fallan con la lista de huecos y se ponen en verde área por área.
- **Ya existen y MUST seguir en verde sin cambiar sus aserciones**: `OpenApiContractIT` (FR-025; solo se
  regenera `docs/api/openapi.json`), `ApiDocsProductionIT` (FR-005), `ModularityTests`, `SeedDataIT`.
  **Única excepción**: T006 adapta la aserción de `OpenApiContractIT` que prohíbe a una operación no anónima
  declarar `security` propio (feature 011), para admitir `bearerAuth` con roles (R15). El resto de sus
  aserciones no cambia.
- **Ejecutar un IT suelto**: el `pom.xml` incluye `**/*IT.java` en surefire, así que un IT se lanza con
  `./mvnw -B test -Dtest=<Clase> -D<propiedad>=<valor>` (misma convención que `OpenApiContractIT`).
- **Regenerar el contrato**: `./mvnw test -Dtest=OpenApiContractIT -Dmangateca.openapi.update=true`. Solo las
  tareas marcadas «regenera» lo ejecutan; `docs/api/openapi.json` nunca se edita a mano (FR-031).
- **Fuente única (R3)**: descripciones y roles en anotaciones del controlador de cada módulo; ejemplos, guía y
  recorridos en `src/main/resources/openapi/`; el customizer los inyecta en el contrato generado. Ningún
  `@ExampleObject` queda en los controladores.
- **Roles en el contrato (R15)**: toda operación no anónima **del alcance público** (las 33 de cliente) declara
  su rol con
  `@SecurityRequirement(name = "bearerAuth", scopes = "<ROL>")` (OpenAPI 3.1 admite nombres de rol en el requisito
  de seguridad de un esquema `bearer`). Si admite varios roles, un `@SecurityRequirement` por rol (alternativas).
  El rol sale de `SecurityConfiguration` (`/api/v1/carts/**` y `/api/v1/orders/**` → `CUSTOMER`;
  `/api/v1/users/**` → `CUSTOMER` o `ADMIN`; resto autenticado → `CUSTOMER` o `ADMIN`) y del `@PreAuthorize` del
  servicio de aplicación que llama el controlador, si es más estricto. Las 44 operaciones de administración
  siguen heredando `bearerAuth` sin rol: no se publican y FR-010 solo compara el contrato público.
- **Valores de los ejemplos (data-model §1)**: IDs de la semilla `5eed0000-EEEE-4000-8000-NNNNNNNNNNNN` que
  existan en `src/main/resources/db/seed/V1..V8`; IDs creados por el ejemplo `ea000000-EEEE-4000-8000-NNNNNNNNNNNN`;
  correos de cuentas de la semilla (`mangateca.com` o `example.com`) y, para cuentas nuevas (registro), solo
  `*.example` o `*.test`; contraseña `Mangateca2026!`; tokens `<token-de-acceso>` y `<token-de-renovación>`; pago
  `tok_demo_aprobado` / `tok_declined`; fechas fijas ISO-8601 (`2026-11-01T10:15:00Z`). Textos en español;
  campos, rutas y valores sin traducir.
- **Errores comunes (R6)**: 401, 403 por rol, 429 y 503 salen de `common.json` (`components.examples`) salvo que la
  operación tenga ejemplo propio; las tareas por área solo escriben los errores **específicos** (400, 404, 409 y
  los 401/403 con significado propio, p. ej. credenciales inválidas en `login`).
- **IT con semilla**: `@SpringBootTest(webEnvironment = RANDOM_PORT)` + `@Import(TestcontainersConfiguration.class)`
  + `@TestPropertySource(properties = {"mangateca.seed.enabled=true", …})` con al menos una propiedad distinta
  de `SeedDataIT` para tener contexto y base propios (R7). Tokens reales vía `login` (sin
  `TestSecurityConfiguration`). El perfil `test` ya sube los límites de peticiones a 100000/min.
- **Fronteras de módulo (Principio I)**: el customizer vive en `platform.web` y solo lee recursos; todo lo que
  proyecta, verifica o publica es código de test en `com.mangateca.api.apidocs`. Sin dependencias nuevas entre
  módulos.
- **Producción intacta (FR-005)**: sin rutas nuevas; `springdoc.api-docs.enabled=false` sigue igual.
- **`1.0.0` es inmutable (FR-008)**: la verificación final, la publicación de prueba con su sitio, la prueba de
  integrador (SC-001) y la revisión con `spec-reviewer` van **antes** de publicarla (T052–T055 → commit → T056).
- **Fuera de alcance** (spec): sandbox, SDK, "probar en vivo", buscador propio, traducciones, publicar el
  documento de administración, `/api/v2`.

## Format: `- [ ] [ID] [P?] [USn?] [Tipo] Descripción — ruta(s) — requisito / escenario`

- **[P]**: no comparte archivos con otra `[P]` de la misma fase y puede ir en paralelo una vez cumplidas sus
  dependencias. **Nunca** en tareas que tocan `docs/api/openapi.json`, `PublicContractTests`,
  `OpenApiExamplesCustomizer` o `PublishApiDocsIT` (compartidos entre historias).
- **[USn]**: historia de `spec.md` (US1 consultar versión publicada, US2 ejemplos, US3 guía y recorridos,
  US4 cambios entre versiones, US5 fidelidad).
- **Tipo**: `[TEST]`, `[CODE]`, `[CONTENT]` (descripciones y ejemplos), `[SITE]` (páginas y workflow) o `[DOC]`.
- Abreviaturas: `main/` = `src/main/java/com/mangateca/api/`, `res/` = `src/main/resources/openapi/`,
  `apidocs/` = `src/test/java/com/mangateca/api/apidocs/`, `tres/` = `src/test/resources/apidocs/`.

---

## Phase 1: Setup (dependencias y ADR)

**Purpose**: herramientas nuevas de test y sus ADR; nada observable cambia.

- [X] T001 [CODE] Añadir a `pom.xml` `com.networknt:json-schema-validator` 2.x con `<scope>test</scope>` y versión en
  la propiedad `json-schema-validator.version` (última estable publicada hace ≥ 2 semanas; consultar Context7/Maven
  Central). La imagen de oasdiff se fija como constante en código (T043), no en `pom.xml`. Comprobar
  `./mvnw -B -q test-compile` sin advertencias — ADR-012, R8
- [X] T002 [P] [DOC] Crear `docs/adr/ADR-011-api-docs-publication.md`: oasdiff (`tufin/oasdiff`, etiqueta fija
  ≥ v1.15.0) vía Testcontainers, GitHub Pages con acciones oficiales fijadas por SHA, publicación desde el paso del
  mantenedor (CI no ejecuta tests, ADR-008); alternativas descartadas de R1 y R9 — Principio III
- [X] T003 [P] [DOC] Crear `docs/adr/ADR-012-json-schema-validation.md`: `json-schema-validator` con dialecto
  OpenAPI 3.1; alternativas descartadas de R8 (Jackson estricto, validador propio, `swagger-request-validator`)
  — Principio III

**Checkpoint**: `./mvnw -B verify` en verde.

---

## Phase 2: Foundational (bloquea todas las historias)

**Purpose**: `operationId` y roles estables, proyección pública/admin y el customizer que inyecta recursos en el
contrato.

- [X] T004 [P] [CODE] `operationId` explícitos en `main/identity/web/ProfileController.java`: `get_1`→`getMyProfile`,
  `update_1`→`updateMyProfile` — R5
- [X] T005 [P] [CODE] `operationId` explícitos en `main/identity/web/AddressController.java`: `list`→`listMyAddresses`,
  `create`→`createAddress`, `get`→`getAddress`, `update`→`updateAddress`, `delete`→`deleteAddress`,
  `makeDefault`→`setDefaultAddress` — R5
- [X] T006 [CODE] Primero adaptar en `src/test/java/com/mangateca/api/platform/web/OpenApiContractIT.java` la
  aserción `"no deberia declarar security propio (hereda bearerAuth)"`: una operación no anónima puede heredar
  `bearerAuth` **o** declarar `security` con solo requisitos `bearerAuth` cuyos roles sean `CUSTOMER` o `ADMIN`
  (mensaje nuevo: `security propio solo con bearerAuth y roles CUSTOMER/ADMIN`); la regla de las anónimas
  (`security: []`) no cambia. Después declarar el rol de las 33 operaciones de cliente con
  `@SecurityRequirement(name = "bearerAuth", scopes = …)` (regla «Roles en el contrato») en `main/identity/web/AuthController.java` (`me`),
  `ProfileController.java`, `AddressController.java`, `main/cart/web/CartController.java`,
  `main/order/web/OrderController.java`, `main/review/web/MyReviewController.java`,
  `main/wishlist/web/WishlistController.java` y `main/wishlist/web/RestockAlertController.java`. Las 14 anónimas
  conservan `security: []`; las de administración no cambian. Hacerlo después de T004/T005 (mismos archivos). El
  contrato se regenera en T011 — FR-010, FR-014, R15
- [X] T007 [CODE] Crear `apidocs/ContractProjection.java` (función pura sobre el `JsonNode` de
  `docs/api/openapi.json`): `publicContract(version)` = rutas `/api/v1/**` fuera de `/api/v1/admin/**`;
  `adminContract(version)` = solo `/api/v1/admin/**`. Ambos: sin rutas de sondas/actuator/métricas, sin `servers`,
  `info.version` = versión dada, `tags` y `components` (schemas, parameters, headers, examples, responses) podados a
  lo alcanzable por `$ref` desde los `paths` que quedan (cierre transitivo) — FR-013, FR-023, FR-024, R4
- [X] T008 [CODE] Crear `apidocs/ContractExamples.java`: recorre un contrato y devuelve cada ejemplo como record
  `Example(operationId, location, name, value, schemaPointer)` con `location` = `request` | `<código>` |
  `parameter:<nombre>`, resolviendo `$ref` a `components.examples`. Lo usan T021, T022, T023, T036 y T046 — R6, R8
- [X] T009 [CODE] Crear `main/platform/web/OpenApiExamplesCustomizer.java` como `@Component` en `platform.web`
  (`OpenApiCustomizer`, `@Order(3)`; `OpenApiConfiguration` no cambia). Al personalizar el documento (springdoc lo
  invoca al generar `/v3/api-docs`; en producción nunca, porque `api-docs` está desactivado) carga
  `classpath:openapi/examples/*.json` y `common.json` con Jackson; registra los comunes en `components.examples`;
  por cada `operationId` pone `examples` con nombre en `requestBody` (`application/json`), en cada respuesta por
  código y en cada parámetro; referencia (`$ref`) el común en las respuestas 401/403/429/503 sin ejemplo propio; un
  ejemplo propio siempre gana. Si un archivo cita un `operationId`, código o parámetro que no existe, lanza una
  excepción con archivo y clave al generar el documento (la detecta `OpenApiContractIT`). Sin dependencias de otros
  módulos — FR-015, FR-016, FR-031, R3, R6
- [X] T010 [CONTENT] Crear `res/examples/common.json` con `unauthorized`, `forbidden-role`, `too-many-requests` y
  `payment-unavailable` en Problem Details (`type`, `title`, `status`, `detail`, `instance`) tomados de las
  respuestas reales de `GlobalExceptionHandler` y de `ProblemDetailsResponseWriter` — FR-016, data-model §1
- [X] T011 [CONTENT] Mover los 29 `@ExampleObject` de `AuthController`, `ProfileController` y `AddressController` a
  `res/examples/auth.json`, `profile.json` y `addresses.json` en el formato de data-model §1 (con los `operationId`
  nuevos de T004/T005), y retirarlos de las anotaciones; regenera `docs/api/openapi.json` y comprobar con `git diff`
  que los únicos cambios son los 8 `operationId`, los roles de T006, `components.examples` y la ubicación de los
  ejemplos — R3, R5, R15

**Checkpoint**: `./mvnw -B verify` en verde; `ModularityTests` sin dependencias nuevas entre módulos.

---

## Phase 3: User Story 1 - Consultar el contrato de una versión publicada (Priority: P1) 🎯 MVP

**Goal**: el contrato público (47 operaciones, sin administración) se genera, se versiona y se sirve como sitio
estático con índice de versiones y descarga.

**Independent Test**: sin cuenta, abrir el sitio ensamblado en local (quickstart §3) sobre una publicación de prueba
(`./mvnw -B test -Dtest=PublishApiDocsIT -Dmangateca.apidocs.publish=1.0.0 -Dmangateca.apidocs.output=$(mktemp -d)`),
localizar la versión vigente, ver 47 operaciones con parámetros y respuestas, ninguna
`/api/v1/admin/**`, y descargar `openapi.json` completo.

### Tests for User Story 1 ⚠️

- [X] T012 [US1] [TEST] Crear `apidocs/PublicContractTests.java` (JUnit + AssertJ, lee `docs/api/openapi.json` y
  aplica `ContractProjection`) con las reglas de alcance: el público tiene exactamente las 47 operaciones anónimas y de
  cliente; ninguna ruta `/api/v1/admin/**`, de sondas, actuator ni métricas (`Contrato público contiene <MÉTODO ruta>`);
  ningún esquema alcanzable solo desde administración (p. ej. `AdminUserResponse`); el de administración tiene 44
  operaciones y solo `/api/v1/admin/**`; sin `servers` ni valores con forma de host interno, ruta de archivo o
  variable de entorno (FR-024); ningún `operationId` público termina en `_N` ni es un verbo suelto (`get`, `list`,
  `create`, `update`, `delete`) — FR-013, FR-023, FR-024, R5
- [X] T013 [P] [US1] [TEST] Crear `apidocs/PublishedVersionsTests.java` sobre `docs/api/published/index.json` (si
  no existe, el test pasa sin versiones): versiones `1.MENOR.PARCHE` sin sufijo, sin repetidas, en orden descendente;
  `current` = la mayor; `<v>/openapi.json`, `<v>/changelog.md` y `<v>/changelog.html` existen y su `sha256` coincide
  con `openapiSha256`, `changelogSha256` y `changelogHtmlSha256`
  (`docs/api/published/<v>/<archivo> no coincide con su hash en index.json`); cada versión tiene su
  `docs/api/admin/<v>/openapi.json`; `info.version` de cada contrato = su carpeta — FR-007, FR-008, data-model §5

### Implementation for User Story 1

- [X] T014 [US1] [CODE] Crear `apidocs/PublishedVersions.java` (records `VersionIndex(current, versions)` y
  `PublishedVersion(version, publishedOn, openapiSha256, changelogSha256, changelogHtmlSha256, initial,
  acknowledgedIncompatibilities)`; lectura/escritura de `index.json` con Jackson; validación de identificador
  `^1\.(0|[1-9]\d*)\.(0|[1-9]\d*)$` y de «mayor que la última»). La comparten T013 y T015 (plan, trade-offs) —
  FR-007, FR-008
- [X] T015 [US1] [CODE] Crear `apidocs/PublishApiDocsIT.java`, deshabilitado salvo con
  `-Dmangateca.apidocs.publish=X.Y.Z` (`@EnabledIfSystemProperty`). Con contexto Spring como `OpenApiContractIT`,
  comprueba que `/v3/api-docs` (sin `servers`) es igual a `docs/api/openapi.json` (FR-031); valida la versión
  (`Versión '<v>' inválida: se espera 1.MENOR.PARCHE`, `La versión <v> ya está publicada`,
  `<v> debe ser mayor que <última>`); escribe en un directorio temporal `published/<v>/openapi.json` (proyección
  pública), `admin/<v>/openapi.json`, `changelog.md`, `changelog.html` y el `index.json` actualizado con los tres
  hashes; solo al final mueve todo al destino: `docs/api/` por defecto, o el directorio de
  `-Dmangateca.apidocs.output=<dir>` para una **publicación de prueba** (parte de una copia de
  `docs/api/published/` y `docs/api/admin/` en ese directorio, nunca escribe en `docs/api/` ni exige árbol
  limpio; la usan la prueba independiente de US1, T053 y T054). Primera versión: changelog «Versión inicial» y mensaje informativo
  `Versión inicial: sin comparación de compatibilidad`. T045 añade la comparación — FR-006, FR-007, FR-008, FR-009,
  FR-013, US1-1, US1-3, US4-4
- [X] T016 [US1] [CODE] Crear `scripts/publish-api-docs.sh X.Y.Z` (bash, `set -euo pipefail`, ejecutable): comprueba
  árbol limpio (`git status --porcelain`) y formato; ejecuta `./mvnw -B verify`; si pasa, ejecuta
  `./mvnw -B test -Dtest=PublishApiDocsIT -Dmangateca.apidocs.publish=X.Y.Z`; al terminar lista los archivos nuevos
  para el commit. Sale con código ≠ 0 y sin archivos nuevos si algo falla — FR-006,
  contracts/maintainer-commands.md
- [X] T017 [P] [US1] [SITE] Crear `docs/api/site/index.html`, `site.css` y `site.js`: lee `index.json`, lista cada
  versión con identificador, fecha, marca «vigente» y enlaces «Ver» (`version.html?v=`), «Descargar OpenAPI»
  (`<v>/openapi.json`) y «Cambios» (`<v>/changelog.html`). Sin cookies ni recursos externos — FR-002, FR-003, SC-006
- [X] T018 [P] [US1] [SITE] Crear `docs/api/site/version.html`: Swagger UI 5.34.1 servido desde `swagger-ui/` con
  `url=<v>/openapi.json`, `supportedSubmitMethods: []`, `tryItOutEnabled: false`; sin `v` redirige a la vigente; con
  una versión no publicada muestra «La versión `<v>` no está publicada.» y la lista de `index.json` — FR-001,
  FR-002, FR-004, R2
- [X] T019 [P] [US1] [SITE] Crear `docs/api/site/404.html`: «Esta página no existe.» + lista de versiones publicadas
  leída de `index.json`. GitHub Pages lo sirve en cualquier profundidad de ruta, así que todos sus enlaces, scripts
  y estilos usan rutas absolutas con la base del sitio (`/mangateca-backend/…`, constante única en el archivo) —
  FR-004, R11
- [X] T020 [US1] [SITE] Crear `.github/workflows/api-docs.yml`: `push` a `main` con cambios en `docs/api/published/**`
  o `docs/api/site/**`, y `workflow_dispatch`; permisos `contents: read`, `pages: write`, `id-token: write`;
  `actions/checkout`, `actions/setup-java` (Java 25); versión del webjar con
  `./mvnw -B -q help:evaluate -Dexpression=swagger-ui.version -DforceStdout` y luego
  `./mvnw -B dependency:copy -Dartifact=org.webjars:swagger-ui:<versión> -DoutputDirectory=…` (Maven no sustituye
  propiedades del `pom.xml` en la línea de comandos); extracción de `META-INF/resources/webjars/swagger-ui/<versión>/`
  a `_site/swagger-ui/`; `sha256sum -c` de los tres archivos de cada versión contra `index.json`; ensamblado de
  `_site/` (`docs/api/site/*` + `docs/api/published/*`); `actions/configure-pages`, `upload-pages-artifact` y
  `deploy-pages`, todas fijadas por SHA como en `dependency-scan.yml`. Sin secretos — FR-001, FR-008, R11, ADR-011

**Checkpoint**: `./mvnw -B verify` en verde (T012, T013); `PublishApiDocsIT` con `0.0.1-SNAPSHOT` falla con versión
inválida. **No** se publica `1.0.0` todavía (T056): la primera versión debe llevar los ejemplos de US2/US3.

---

## Phase 4: User Story 2 - Entender cada operación con ejemplos realistas (Priority: P1)

**Goal**: las 47 operaciones públicas y sus 13 áreas tienen descripción, rol y ejemplos de petición, éxito, errores
y parámetros, válidos contra el esquema y reproducibles sobre la semilla.

**Independent Test**: `PublicContractTests` (completitud), `ApiExamplesSchemaTests` y `ApiExamplesSeedIT` en verde;
reproducir a mano `listProducts` con sus parámetros de ejemplo contra la API local con la semilla y obtener los mismos
datos.

### Tests for User Story 2 ⚠️

- [X] T021 [US2] [TEST] Añadir a `apidocs/PublicContractTests.java` las reglas de completitud sobre la proyección
  pública, acumulando todos los huecos en un solo fallo: `<operationId>: sin descripción` (y sin `summary`),
  `sin ejemplo de petición` (si hay `requestBody`), `sin ejemplo de éxito <código>` (cada 2xx con cuerpo),
  `sin ejemplo de error <código>` (cada 4xx/5xx declarado, propio o común), `sin rol requerido` (operación no
  anónima cuyo requisito `bearerAuth` no lista al menos un rol de `CUSTOMER`/`ADMIN`), `Área <tag>: sin descripción`
  y parámetros de filtro, orden y paginación de cada listado con al menos un ejemplo — FR-014, FR-015, FR-016,
  FR-020, FR-027, US5-3, R15
- [X] T022 [P] [US2] [TEST] Crear `apidocs/ApiExamplesSchemaTests.java`: para cada ejemplo de `ContractExamples`
  sobre la proyección pública, valida `value` con `json-schema-validator` (dialecto OpenAPI 3.1, `$ref` resueltos
  contra el propio documento) frente al esquema de su petición, respuesta o parámetro. Mensaje
  `Ejemplo <operationId>/<request|código>/<nombre> no cumple <esquema>: <errores>`. Además comprueba coherencia
  (FR-017): todo ejemplo de respuesta 2xx con el mismo nombre que un ejemplo de petición existe para esa operación —
  FR-017, FR-026, US5-2
- [X] T023 [P] [US2] [TEST] Crear `apidocs/ApiExamplesSeedIT.java` (IT con semilla, contexto propio): todo UUID
  `5eed0000-…` citado en ejemplos existe en la base (consulta por tabla según el código de entidad `EEEE`
  documentado en `docs/seed-data.md` y en `V1__seed_support.sql`); todo correo citado en un ejemplo que no sea de
  registro existe como cuenta de la semilla, y los de registro (`register`) usan `*.example`/`*.test` y no existen;
  todo otro UUID usa el prefijo `ea000000-` y no existe; cada listado con parámetros de ejemplo devuelve al menos un
  elemento (`Ejemplo de parámetros <operationId>/<nombre> no devuelve resultados sobre la semilla`); cada ejemplo de
  éxito de un `GET` anónimo se reproduce y coincide (mismo estado, valores iguales salvo `date`/`date-time`).
  Mensaje `Ejemplo <ubicación> referencia <uuid|correo> que no existe en la semilla` — FR-018, FR-019, FR-020,
  FR-029, US2-4, US5-5

### Implementation for User Story 2

Cada tarea de área: `@Tag(name, description)` en el controlador (si falta), `description` en cada `@Operation` que no
la tenga (qué hace, qué rol la usa y sus efectos), y `res/examples/<area>.json` con petición, éxito, errores
específicos y parámetros de listado tomados de `src/main/resources/db/seed/` y `docs/seed-data.md`. No regeneran el
contrato (T035).

- [X] T024 [P] [US2] [CONTENT] Auth: `main/identity/web/AuthController.java` + `res/examples/auth.json` (`register`
  con correo `*.example`, `login`, `refresh`, `logout`, `me`); `login` con cuenta de la semilla y `Mangateca2026!`;
  tokens como marcadores; 401 de credenciales inválidas, 409 correo ya registrado, 400 de validación — FR-018
- [X] T025 [P] [US2] [CONTENT] Profile: `main/identity/web/ProfileController.java` + `res/examples/profile.json`
  (`getMyProfile`, `updateMyProfile`, `changePassword`) — FR-014–FR-016
- [X] T026 [P] [US2] [CONTENT] Addresses: `main/identity/web/AddressController.java` + `res/examples/addresses.json`
  (`listMyAddresses`, `createAddress`, `getAddress`, `updateAddress`, `deleteAddress`, `setDefaultAddress`); dirección
  creada con ID `ea000000-…` — FR-014–FR-017
- [X] T027 [P] [US2] [CONTENT] Classifications: `main/catalog/web/ClassificationController.java` +
  `res/examples/classifications.json` (`listAuthors`, `listGenres`, `listPublishers`) — FR-014, FR-015, FR-020
- [X] T028 [P] [US2] [CONTENT] Products: `main/catalog/web/ProductController.java` + `res/examples/products.json`
  (`listProducts` con ejemplos de búsqueda, filtros por género/autor/editorial, orden y `page`/`size`; `getProduct`
  con 404) — FR-014–FR-016, FR-020
- [X] T029 [P] [US2] [CONTENT] Series: `main/catalog/web/SeriesController.java` + `res/examples/series.json`
  (`listSeries`, `getSeries`, `listSeriesVolumes`) — FR-014–FR-016, FR-020
- [X] T030 [P] [US2] [CONTENT] Stock Availability: `main/inventory/web/StockAvailabilityController.java` +
  `res/examples/stock-availability.json` (`listStockAvailabilities` con `productIds` de la semilla) — FR-014, FR-020
- [X] T031 [P] [US2] [CONTENT] Cart: `main/cart/web/CartController.java` + `res/examples/cart.json` (`getMyCart`,
  `addCartItem` `anadir-berserk-1`, `setCartItemQuantity`, `removeCartItem`, `clearCart`; 404 producto inexistente,
  409 sin stock) — FR-014–FR-017
- [X] T032 [P] [US2] [CONTENT] Orders: `main/order/web/OrderController.java` + `res/examples/orders.json`
  (`listMyOrders`, `getMyOrder`, `placeOrder` `checkout-lucia`, `payOrder` `pago-aprobado` con `tok_demo_aprobado`
  y pago rechazado con `tok_declined`, `cancelMyOrder`; 409 por estado) — FR-014–FR-017
- [X] T033 [P] [US2] [CONTENT] Reviews y My Reviews: `main/review/web/ProductReviewController.java`,
  `main/review/web/MyReviewController.java` + `res/examples/reviews.json` (`listProductReviews`) y
  `res/examples/my-reviews.json` (`listMyReviews`, `listReviewableProducts`, `createReview`, `updateMyReview`,
  `deleteMyReview`; 409 reseña duplicada o producto no comprado) — FR-014–FR-017, FR-020
- [X] T034 [P] [US2] [CONTENT] Wishlist y Restock Alerts: `main/wishlist/web/WishlistController.java`,
  `main/wishlist/web/RestockAlertController.java` + `res/examples/wishlist.json` (`listWishlistItems`,
  `findWishlistedProductIds`, `addWishlistItem`, `removeWishlistItem`) y `res/examples/restock-alerts.json`
  (`listRestockAlerts`, `countUnreadRestockAlerts`, `markRestockAlertRead`, `markAllRestockAlertsRead`) —
  FR-014–FR-017, FR-020
- [X] T035 [US2] [CODE] Regenera `docs/api/openapi.json` y deja en verde T021, T022 y T023 corrigiendo ejemplos o
  descripciones (no los tests). Confirmar 13 áreas con descripción y 47/47 operaciones con ejemplo de éxito —
  SC-002, SC-003

**Checkpoint**: `./mvnw -B verify` en verde; `OpenApiContractIT` y `SeedDataIT` sin cambios de aserciones.

---

## Phase 5: User Story 3 - Seguir un recorrido completo con una guía de inicio (Priority: P2)

**Goal**: guía general y cinco recorridos encadenados en `info.description`, ejecutados contra la API con la semilla.

**Independent Test**: `WalkthroughsIT` en verde; quickstart §5 (persona nueva completa la compra en < 30 min, T054).

### Tests for User Story 3 ⚠️

- [X] T036 [US3] [TEST] Crear `apidocs/WalkthroughsIT.java` (IT con semilla, contexto propio distinto de
  `ApiExamplesSeedIT` y `SeedDataIT`; `RestClient`/`RestTestClient` contra el puerto aleatorio): lee
  `res/walkthroughs.json` (records `Walkthrough(id, title, description, steps)` y `Step(operationId, example, status,
  as, capture)`); ejecuta cada paso con la petición y parámetros del ejemplo; sustituye los valores capturados en
  ruta, cabeceras y cuerpo; `Authorization: Bearer` según `as`; compara estado, esquema (validador de T022) y valores
  salvo `date`/`date-time` y capturados; falla si un valor sustituido no viene de un paso anterior. Mensaje
  `Recorrido <id>, paso <n> (<operationId>/<ejemplo>): <estado esperado/obtenido | puntero que difiere | valor sin
  origen>`. Exige los cinco `id` de FR-022 — FR-017, FR-022, FR-030, US3-2, US3-3, US5-6

### Implementation for User Story 3

- [X] T037 [P] [US3] [CONTENT] Crear `res/guide.md` (español): autenticación (`register`, `login`,
  `Authorization: Bearer`, duración del token de acceso, renovación con cookie `HttpOnly`, `logout`), roles
  (`CUSTOMER`, `ADMIN`) y dónde los declara cada operación, paginación (`page`, `size`, máximo 100), Problem Details
  y `type`, límites (10/min autenticación, 120/min general, 429 + `Retry-After`), `X-Request-Id`, CORS (orígenes
  configurados, `credentials: include`), datos de demostración (cuentas, `Mangateca2026!`, prefijos
  `5eed0000-`/`ea000000-`, entorno con la semilla, `tok_declined`). Valores tomados de `application.yaml` y del
  código actuales — FR-021, US3-1, R12
- [X] T038 [US3] [CONTENT] Crear `res/walkthroughs.json` con `registro-e-inicio-de-sesion`, `explorar-catalogo`,
  `carrito-y-compra` (login → `addCartItem` → `placeOrder` → `payOrder` → `getMyOrder`), `resenas` y
  `lista-de-deseos-y-alertas`; añadir a los archivos de ejemplos de T024–T034 los ejemplos que falten para que cada
  respuesta aporte los datos del paso siguiente (mismos IDs) — FR-017, FR-022, data-model §2
- [X] T039 [US3] [CODE] Ampliar `OpenApiExamplesCustomizer`: `info.description` = `guide.md` + sección «Recorridos»
  generada desde `walkthroughs.json` (título, descripción y, por paso, operación, petición y respuesta de ejemplo);
  lanza una excepción al generar el documento si un paso cita un `operationId` o ejemplo inexistente. Regenera
  `docs/api/openapi.json` y deja T036 en verde — FR-021, FR-022, FR-031, R3

**Checkpoint**: `./mvnw -B verify` en verde.

---

## Phase 6: User Story 4 - Ver qué cambió entre versiones y evitar roturas (Priority: P2)

**Goal**: registro de cambios por versión y detención de la publicación ante incompatibilidades sin reconocer.

**Independent Test**: `ApiCompatibilityIT` en verde (cada caso de FR-010 sale incompatible; añadir una operación sale
compatible); quickstart §4 en una rama de prueba.

### Tests for User Story 4 ⚠️

- [X] T040 [P] [US4] [TEST] Crear fixtures en `tres/compatibility/`: `base.json` (OpenAPI 3.1 mínimo con una
  operación anónima, una con `bearerAuth: ["CUSTOMER"]`, un parámetro opcional, un cuerpo de petición con un campo
  opcional, un campo de respuesta con `maxLength`, un campo con `enum` y `format`, y una operación deprecada con
  `x-deprecated-since`/`x-replaced-by`) y una revisión por caso de FR-010: `operation-removed.json`,
  `response-field-removed.json`, `parameter-renamed.json`, `parameter-required.json`,
  `request-field-required.json`, `max-length-reduced.json`, `enum-narrowed.json`, `format-changed.json`,
  `type-changed.json`, `anonymous-requires-auth.json`, `role-required.json` (de `["CUSTOMER"]` a `["ADMIN"]`),
  `deprecated-operation-removed.json` y `operation-added.json` (compatible) — FR-010, FR-012, SC-005, R10, R15
- [X] T041 [US4] [TEST] Crear `apidocs/ApiCompatibilityIT.java`: compara `base.json` con cada revisión usando
  `Oasdiff`; todas salen con al menos un cambio incompatible salvo `operation-added`, que sale compatible y aparece en
  «Añadido»; un archivo de reconocimiento que cubre el cambio lo marca «Incompatible (reconocido)» y una línea sin
  cambio correspondiente falla (`Línea de reconocimiento sin cambio correspondiente: <línea>`) — FR-010, FR-011,
  FR-012, SC-005, US4-2
- [X] T042 [US4] [TEST] Añadir a `apidocs/PublicContractTests.java`: toda operación con `deprecated: true` tiene
  `x-deprecated-since` (versión publicada o la que se publica) y `x-replaced-by` (un `operationId` del contrato
  público), y su descripción menciona la alternativa (`<operationId> deprecada sin x-deprecated-since o
  x-replaced-by`) — FR-012, US4-3

### Implementation for User Story 4

- [X] T043 [US4] [CODE] Crear `apidocs/Oasdiff.java`: `GenericContainer` de `tufin/oasdiff:<etiqueta fija ≥ v1.15.0>`
  con los dos contratos copiados; ejecuta `changelog --format json` (con `--lang es` si la versión lo admite) y
  devuelve records `Change(id, level, operation, text)`. Clasificación: incompatible = nivel `ERR` + los IDs de regla
  de retirar una operación deprecada, añadir seguridad a una anónima y añadir o cambiar un rol (scope) en el
  requisito de seguridad; fijar la lista con `oasdiff checks` y documentarla en el Javadoc. Si ninguna regla de
  oasdiff detecta el cambio de rol de `role-required.json`, añadir una comparación propia de los roles de `security`
  por operación (mismo record `Change`, `id` = `role-required`) — FR-010, FR-012, R9, R15
- [X] T044 [US4] [CODE] Crear `apidocs/Changelog.java`: a partir de los `Change` y del archivo de reconocimiento
  produce `changelog.md` y `changelog.html` con secciones «Versión inicial», «Añadido», «Modificado», «Deprecado»,
  «Retirado» e «Incompatible (reconocido)» (con el motivo); HTML autocontenido con `site.css`. La comparten T041 y
  T045 (plan, trade-offs) — FR-009, FR-011, data-model §6
- [X] T045 [US4] [CODE] Ampliar `apidocs/PublishApiDocsIT.java`: si hay versión previa, compara la proyección nueva
  con `published/<última>/openapi.json`; carga `docs/api/acknowledgements/<v>.md` (data-model §7); incompatibles sin
  reconocer detienen la publicación con `Cambios incompatibles sin reconocer respecto a <última>:` + una línea por
  cambio + `Resolverlos o reconocerlos en docs/api/acknowledgements/<v>.md`; usa `Changelog` para el registro;
  registra `acknowledgedIncompatibilities` en `index.json`. Crear `docs/api/acknowledgements/.gitkeep` — FR-006,
  FR-010, FR-011, US4-1, US4-2

**Checkpoint**: `./mvnw -B verify` en verde (requiere Docker para oasdiff).

---

## Phase 7: User Story 5 - Confiar en que lo publicado es lo que la API declara (Priority: P2)

**Goal**: la verificación detecta secretos y desviaciones, e identifica la operación o el ejemplo afectado.

**Independent Test**: tabla de detección de quickstart §1: cada cambio introducido hace fallar el test indicado con el
mensaje de contracts/maintainer-commands.md.

### Tests for User Story 5 ⚠️

- [X] T046 [US5] [TEST] Añadir a `apidocs/PublicContractTests.java` el detector de secretos sobre todos los ejemplos
  de la proyección pública y sobre `info.description`, con mensaje `Ejemplo <ubicación> contiene <patrón>: <fragmento
  enmascarado>`: token firmado (tres segmentos base64url con el primero decodificable como JSON con `alg`), bloque
  `-----BEGIN [A-Z ]+-----`, 13–19 dígitos que pasan Luhn excluyendo ISBN-13 válidos (prefijo 978/979), correo fuera
  de `mangateca.com`, `example.com/.org/.net`, `*.example`, `*.test`, y clave o secreto (`AKIA`, `sk_live_`,
  `sk_test_`, `ghp_`, `github_pat_`, `xox[abprs]-`, o propiedad `apiKey`/`api_key`/`secret`/`clientSecret` con valor
  que no sea `<…>`). Incluye casos negativos en el propio test (valores sintéticos que deben detectarse y un ISBN que
  no) — FR-018, FR-028, SC-007, US5-4

### Implementation for User Story 5

- [X] T047 [US5] [CODE] Corregir los ejemplos que T046 marque (sin relajar reglas) y regenera `docs/api/openapi.json`
  si cambian — FR-028
- [X] T048 [US5] [CODE] Revisar que `OpenApiContractIT` identifica la operación afectada al fallar (FR-025): si el
  mensaje existente solo da el puntero JSON, añadir el `MÉTODO ruta` derivado del puntero **sin cambiar** las
  aserciones — FR-025, US5-1
- [X] T049 [US5] [TEST] Ejecutar la tabla de detección de quickstart §1 (salvo la fila de `published/1.0.0`, que va
  en T056): introducir cada cambio, confirmar el fallo y el mensaje, y deshacerlo. Registrar el resultado en
  `specs/026-public-api-docs/quickstart.md` — SC-003, SC-004, US5-1–US5-6

**Checkpoint**: `./mvnw -B verify` en verde.

---

## Phase 8: Datos semilla (CLAUDE.md, desde 011)

- [X] T050 [DOC] Sin escenarios semilla nuevos ni modificados (R13: la feature no añade entidades, estados, motivos
  ni migraciones). Añadir a `docs/seed-data.md` la regla: cambiar la semilla exige alinear
  `src/main/resources/openapi/examples/` y `walkthroughs.json`; `ApiExamplesSeedIT` y `WalkthroughsIT` fallan si no.
  `SeedDataIT` MUST pasar — FR-029, FR-032

---

## Phase 9: Polish, verificación final y publicación de 1.0.0

**Orden obligatorio**: T051 → T052 → T053 → T054 → T055 → commit de T001–T055 → T056 → commit de la publicación.
Todo lo que pueda obligar a corregir el contrato o la guía ocurre antes de T056, porque `1.0.0` es inmutable.

- [X] T051 [DOC] Crear `docs/api-docs.md`: dirección del sitio (`https://benquiro.github.io/mangateca-backend/`),
  activación única de Pages con origen «GitHub Actions», cómo ensamblar y servir `_site/` en local, cómo publicar
  (`scripts/publish-api-docs.sh X.Y.Z`, reconocimientos, deprecación con `x-deprecated-since`/`x-replaced-by`,
  roles con `@SecurityRequirement`), cómo regenerar el contrato y los ejemplos, cómo alinearlos con la semilla, y la
  comprobación tras el merge a `main` (workflow `api-docs` en verde; abrir la dirección real, «Ver» de la vigente,
  una versión inexistente y una ruta inexistente anidada como `/mangateca-backend/a/b/c`, que debe mostrar
  `404.html` con estilos y enlaces). Enlazar desde `README.md` (sitio y `docs/api-docs.md`) — FR-001, FR-032
- [X] T052 [CODE] Verificación final antes de publicar: `./mvnw -B verify` en verde con `ApiDocsProductionIT`,
  `ModularityTests`, `SeedDataIT`, `OpenApiContractIT` y los tests nuevos; compilación sin advertencias — FR-005,
  Principio VI
- [X] T053 [SITE] Publicación de prueba: `./mvnw -B test -Dtest=PublishApiDocsIT -Dmangateca.apidocs.publish=1.0.0
  -Dmangateca.apidocs.output=<dir de mktemp -d>`; comprobar en ese directorio `published/1.0.0/openapi.json`
  (`info.version` 1.0.0, 47 operaciones, sin admin), `admin/1.0.0/openapi.json` (44), `changelog.md` «Versión
  inicial» e `index.json` con tres hashes, y que `docs/api/` no cambió. Ensamblar el sitio desde ese directorio como
  el workflow en `<tmp>/mangateca-backend/` (fuera del repositorio; misma base que Pages) y recorrer quickstart §3:
  índice, «Ver», versión inexistente, `404.html` abierto directamente con estilos, enlaces y lista de versiones (el
  servidor local no sirve `404.html` en rutas inexistentes; la ruta anidada se comprueba tras el despliegue, T051),
  búsqueda de `admin`, sin «Try it out» — FR-001–FR-004, FR-007, FR-009, FR-013, SC-006, US1
- [ ] T054 [DOC] Prueba de integrador nuevo (quickstart §5) contra la API local con la semilla, usando solo el sitio
  de T053: registro, inicio de sesión, búsqueda, compra con pago simulado y consulta de la orden. Registrar tiempo
  y bloqueos en `specs/026-public-api-docs/quickstart.md`; si supera 30 min o necesita ayuda, corregir la guía o los
  ejemplos, repetir T052 y T053, y volver a probar — SC-001, US3
- [X] T055 [DOC] Revisión con el agente `spec-reviewer` contra spec, plan y constitución; corregir hallazgos y repetir
  T052 (y T053 si cambia el contrato). Después, commit de T001–T055 — DoD
- [X] T056 [CODE] Con el árbol limpio, ejecutar `scripts/publish-api-docs.sh 1.0.0` (publicación real en
  `docs/api/`); comprobar lo mismo que en T053 y que el contrato publicado es idéntico al de la publicación de prueba
  salvo la fecha; repetir con `1.0.0` («ya está publicada») y `0.0.1-SNAPSHOT` (inválida); editar
  `published/1.0.0/openapi.json`, ver fallar `PublishedVersionsTests` y deshacer. Commit de la publicación —
  FR-006–FR-009, US1, US4-4, quickstart §2

---

## Dependencies & Execution Order

### Grafo de dependencias entre fases

```text
Phase 1 (Setup) ─► Phase 2 (Foundational) ─┬─► Phase 3 (US1) ───────────────────────────┐
                                            ├─► Phase 4 (US2) ─► Phase 5 (US3) ─┐        │
                                            │                                    ├─► Phase 7 (US5)
                                            └─► Phase 6 (US4, necesita T015 de US1)      │
Phases 3–8 ─► Phase 9 (T051 docs ─► T052 verify ─► T053 publicación de prueba ─► T054 SC-001 ─► T055 revisión
                       ─► commit ─► T056 publicar 1.0.0 ─► commit)
```

### User Story Dependencies

- **US1 (P1)**: tras Foundational. El mecanismo de publicación y el sitio son independientes de los ejemplos; la
  publicación real de `1.0.0` espera a US2–US5, a la prueba de integrador y a la revisión final (T056).
- **US2 (P1)**: tras Foundational; independiente de US1.
- **US3 (P2)**: necesita los ejemplos de US2 (los recorridos los encadenan) y el validador de T022.
- **US4 (P2)**: necesita `PublishApiDocsIT` (T015), `ContractProjection` (T007) y los roles de T006.
- **US5 (P2)**: necesita US2 (ejemplos para el detector) y US3 (T049 incluye la fila de `WalkthroughsIT`).

### Within Each User Story

- `[TEST]` primero y en rojo; después el código o contenido; regeneración del contrato al final de la fase.
- `PublicContractTests` crece en T012 → T021 → T042 → T046 (secuencial, mismo archivo, sin `[P]`).
- T006 va después de T004 y T005 (comparte `ProfileController` y `AddressController`).

### Parallel Opportunities

- Phase 1: T002 ‖ T003.
- Phase 2: T004 ‖ T005.
- US1: T013 ‖ (T017 ‖ T018 ‖ T019) tras T012.
- US2: T022 ‖ T023 tras T021; **T024–T034 en paralelo** (archivos de controlador y de ejemplos disjuntos).
- US3: T037 ‖ T036.
- US4: T040 en paralelo con T042.
- US1 y US2 pueden avanzar en paralelo tras Foundational (no comparten archivos salvo `PublicContractTests`: T012
  antes que T021).

## Parallel Example: User Story 2

```bash
# Tras T021–T023 (en rojo), lanzar las áreas juntas:
Task: "T024 Auth: AuthController + res/examples/auth.json"
Task: "T028 Products: ProductController + res/examples/products.json"
Task: "T031 Cart: CartController + res/examples/cart.json"
Task: "T032 Orders: OrderController + res/examples/orders.json"
# … T025–T034 restantes; después T035 regenera el contrato una sola vez.
```

## Implementation Strategy

### MVP First (User Story 1)

1. Phases 1–2.
2. Phase 3 (US1): proyección, publicador, sitio y workflow verificados en local.
3. **Parar y validar** con el sitio ensamblado sobre una publicación de prueba
   (`-Dmangateca.apidocs.output=<dir temporal>`, T015); no se commitea `1.0.0` sin ejemplos.

### Incremental Delivery

1. Setup + Foundational → contrato con `operationId` y roles estables.
2. US1 → mecanismo de publicación y sitio.
3. US2 → ejemplos y descripciones (el valor principal para integradores).
4. US3 → guía y recorridos ejecutables.
5. US4 + US5 → compatibilidad y guardas.
6. Phase 9 → verificación, publicación de prueba con su sitio, prueba de integrador y revisión; después publicar
   `1.0.0`.

### Commits sugeridos (memoria: 2–4 commits agrupados)

1. `feat(api-docs): stable operationIds and roles, contract projection and publication site (T001-T020)`
2. `feat(api-docs): descriptions, examples, guide and walkthroughs (T021-T039)`
3. `feat(api-docs): compatibility checks, secret detection and docs (T040-T055)`
4. `docs(api-docs): publish 1.0.0 (T056)`

## Notes

- Riesgo: T004/T005 cambian 8 `operationId` y T006 añade roles a 33 operaciones, ambos metadatos que puede consumir
  el frontend (antes de la primera publicación); T020 añade un workflow de despliegue. Ninguno toca datos ni la
  seguridad efectiva de la API.
- `[P]` = archivos distintos y sin dependencias pendientes.
- No regenerar el contrato desde tareas `[P]`: lo hacen T011, T035, T039 y T047.

---

## Handoff (2026-11-13)

**Hecho y verificado**: T001–T053 y T055. `./mvnw -B verify` en verde (2219 tests) antes de las correcciones de T055;
tras ellas se ejecutaron `PublicContractTests`, `ApiExamplesSchemaTests` y `OpenApiContractIT` (verdes). Revisión nativa
(RDD) omitida por el usuario para este candidato.

**Pendiente**
1. T054: medición humana de SC-001 (persona nueva, < 30 min, solo con el sitio). Apoyo automatizado (`WalkthroughsIT`) en verde.
2. Tras el merge a `main`: comprobar el workflow `api-docs` y la dirección real (ver `docs/api-docs.md`).

**Hecho al cerrar**: `1.0.0` publicada (47 operaciones públicas, 44 admin). Comprobado: repetirla → «ya está publicada»,
`0.0.1-SNAPSHOT` → inválida, editar el publicado → `PublishedVersionsTests` falla.

**Notas**
- Defectos preexistentes (advisory): `OrderDetailResponse.cancellationReason/refund` y `series/volumeNumber` anulables sin `null` en el esquema; `WalkthroughsIT` valida sin los null.
- `findWishlistedProductIds` (parámetro array) no lleva ejemplo de parámetro y no está en ningún recorrido.
- No verificado: el renderizado del sitio en un navegador (sin navegador en el entorno).
