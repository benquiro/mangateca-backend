# Research: Documentación pública de la API

**Feature**: `026-public-api-docs` | **Fecha**: 2026-11-13 | **Spec**: [spec.md](spec.md)

Cada decisión sigue el formato Decisión / Motivo / Alternativas descartadas.

## Punto de partida (verificado en el código)

- `docs/api/openapi.json`: OpenAPI **3.1.0**, `info.version = 0.0.1-SNAPSHOT`, 91 operaciones, todas
  con `operationId` explícito y único. Sin `servers` (el IT los elimina).
- `OpenApiContractIT` (feature 011) compara `/v3/api-docs` con la copia versionada y audita éxito,
  errores `problem+json`, 429 con `Retry-After` y `security: []` en las 14 anónimas. Regeneración:
  `./mvnw test -Dtest=OpenApiContractIT -Dmangateca.openapi.update=true`.
- `OpenApiConfiguration` (`platform.web`) ya tiene dos `OpenApiCustomizer` (429 y `X-Request-Id`).
- springdoc 3.2.0; Swagger UI 5.34.1 como webjar gestionado en `pom.xml` (feature 020, T030).
  `springdoc.api-docs.enabled=false` y `swagger-ui.enabled=false` en `application.yaml`; solo `dev` y
  `test` los activan.
- Alcance público: 47 operaciones, 13 áreas (`Auth`, `Profile`, `Addresses`, `Classifications`,
  `Products`, `Series`, `Stock Availability`, `Cart`, `Orders`, `Reviews`, `My Reviews`,
  `Wishlist`, `Restock Alerts`); solo 3 áreas con descripción. 16 operaciones reciben cuerpo. Errores
  declarados: 429 ×47, 400 ×40, 401 ×35, 403 ×24, 404 ×18, 409 ×10, 503 ×1.
- `operationId` genéricos en el alcance público: `get_1`, `update_1` (Profile) y `list`, `create`,
  `get`, `update`, `delete`, `makeDefault` (Addresses).
- Semilla: `db/seed/V1..V8`, solo con `mangateca.seed.enabled=true`; IDs `5eed0000-EEEE-4000-8000-…`;
  contraseña común `Mangateca2026!`; fechas relativas a `now()`.
- Pasarela simulada: aprueba cualquier `paymentToken` salvo `tok_declined`; no usa números de
  tarjeta. Página máxima: `PageParams.MAX_SIZE = 100`.
- Repositorio público en GitHub (`gh repo view` → `PUBLIC`); el único workflow es `dependency-scan`.

## R1. Dónde se publica

- **Decisión**: **GitHub Pages** del propio repositorio, desplegado por un workflow nuevo
  (`.github/workflows/api-docs.yml`) con las acciones oficiales de Pages, a partir de archivos ya
  verificados y versionados en `docs/api/published/`. Dirección:
  `https://benquiro.github.io/mangateca-backend/`.
- **Motivo**: el repositorio es público, por lo que Pages no tiene coste ni cuenta extra; el sitio es
  estático y separado de la API (FR-001, FR-005); el despliegue solo copia archivos inmutables, así
  que no necesita compilar ni ejecutar tests en CI (se mantiene la decisión de ADR-008). Leer el sitio
  no consume cuota de la API.
- **Alternativas descartadas**:
  - Servir la documentación desde la API en producción: lo prohíbe 020 (FR-011a) y FR-005.
  - Almacenamiento de objetos (S3, GCS) o un hosting de documentación externo: cuenta, credenciales
    y secretos nuevos para un sitio estático pequeño.
  - Generar el sitio en CI ejecutando la verificación completa: CI no ejecuta tests hoy (ADR-008) y
    Testcontainers en CI es un cambio de alcance; la verificación ya corre en el paso del mantenedor.

## R2. Visor del sitio

- **Decisión**: **Swagger UI 5.34.1** en modo estático, tomado del webjar ya gestionado en `pom.xml`,
  con `supportedSubmitMethods: []` (sin "probar en vivo") y `tryItOutEnabled: false`. Páginas
  propias mínimas: `index.html` (índice de versiones), `version.html?v=X.Y.Z` (visor) y `404.html`.
- **Motivo**: cero dependencias nuevas y la misma versión ya corregida de DOMPurify (020, T030).
  Swagger UI renderiza `info.description` en Markdown (guía, R6) y los `examples` con nombre por
  respuesta. "Probar en vivo" queda fuera de alcance según la spec.
- **Alternativas descartadas**:
  - Redoc o Scalar: mejores para lectura larga, pero dependencia nueva con ADR para el mismo
    resultado.
  - Generador de sitio (MkDocs, Docusaurus): cadena de herramientas Node/Python nueva.
  - Cargar Swagger UI desde un CDN: versión fuera del control de `pom.xml` y de Dependency-Check.

## R3. Dónde viven ejemplos, descripciones y guía

- **Decisión**:
  - **Descripciones** de operaciones y áreas: en las anotaciones (`@Operation(description=…)`,
    `@Tag(name, description)`) de cada controlador, en su módulo.
  - **Ejemplos**: archivos JSON por área en `src/main/resources/openapi/examples/<area>.json`,
    indexados por `operationId`, más `common.json` con los ejemplos compartidos (401, 403, 429, 503).
    Un `OpenApiCustomizer` nuevo (`OpenApiExamplesCustomizer`, `platform.web`) los inyecta en el
    documento generado. Los 29 `@ExampleObject` existentes se mueven a esos archivos.
  - **Guía y recorridos**: `src/main/resources/openapi/guide.md` y
    `src/main/resources/openapi/walkthroughs.json`; el mismo customizer compone `info.description`
    con la guía y una sección "Recorridos" generada desde los recorridos y los ejemplos.
- **Motivo**: todo entra en el contrato que genera la API, que `OpenApiContractIT` compara con
  `docs/api/openapi.json` (FR-025, FR-031): ejemplos, guía y recorridos se versionan dentro del
  mismo documento y llegan a cada instantánea publicada sin copias a mano. El Swagger UI de `dev`
  también los muestra. En producción el customizer nunca se invoca (`api-docs` desactivado), así que
  no cambia la superficie (FR-005).
- **Alternativas descartadas**:
  - `@ExampleObject` en línea (patrón actual en 3 controladores): ~140 bloques JSON multilínea en
    los controladores; la coherencia entre ejemplos encadenados (FR-017) queda repartida en 9
    módulos y la sección de recorridos no puede reutilizarlos.
  - Añadir los ejemplos solo al publicar (fusión fuera del contrato generado): el contrato
    verificado y el publicado divergen y el Swagger UI de `dev` no los muestra.
  - Guía como página Markdown aparte del contrato: necesita un renderizador en el sitio y se
    versiona por separado.

## R4. Proyección pública y documento de administración

- **Decisión**: código de **test** (`apidocs.ContractProjection`) que, a partir de
  `docs/api/openapi.json`, produce: (a) el **contrato público**: rutas `/api/v1/**` fuera de
  `/api/v1/admin/**`, sin etiquetas ni componentes (esquemas, parámetros, cabeceras, ejemplos) que
  solo usen las de administración; (b) el **documento de administración**: solo `/api/v1/admin/**`,
  con la misma poda. Ambos fijan `info.version` al identificador publicado y no llevan `servers`.
- **Motivo**: FR-013, FR-023, FR-024. La poda por alcanzabilidad de `$ref` garantiza que el contrato
  descargable no revela esquemas de administración. Al ser función pura sobre la copia verificada, la
  misma proyección sirve a la verificación (R8) y a la publicación (R9).
- **Alternativas descartadas**:
  - Dos `GroupedOpenApi` de springdoc (público/admin): añade dos rutas de documentación en
    `dev`/`test` y duplica la comparación de 011; la proyección sobre un único contrato es más simple.
  - Filtrar solo `paths` sin podar componentes: el JSON descargado conservaría esquemas como
    `AdminUserResponse`.

## R5. `operationId` estables antes de la primera versión

- **Decisión**: dar `operationId` explícitos a las 8 operaciones públicas genéricas:
  `get_1`→`getMyProfile`, `update_1`→`updateMyProfile`, `list`→`listMyAddresses`,
  `create`→`createAddress`, `get`→`getAddress`, `update`→`updateAddress`, `delete`→`deleteAddress`,
  `makeDefault`→`setDefaultAddress`. Un test exige que ningún `operationId` público termine en `_N`
  ni sea un verbo suelto.
- **Motivo**: los ejemplos se indexan por `operationId` y los generadores de clientes lo usan como
  nombre de método; cambiarlo después de `1.0.0` sería un cambio incompatible. Antes de la primera
  publicación no rompe a nadie (el contrato no está publicado).
- **Alternativas descartadas**: indexar ejemplos por `MÉTODO ruta`: funciona, pero deja nombres
  generados por springdoc en el contrato publicado.

## R6. Formato de ejemplos y ejemplos compartidos

- **Decisión**: ver [data-model.md](data-model.md) §1. Por operación: `request`, `responses.<código>`
  y `parameters.<nombre>`, cada uno un mapa `nombre → {summary, value}`. Los errores genéricos
  (401 sin token, 403 por rol, 429, 503) se definen una vez en `components.examples` y el customizer
  los referencia (`$ref`) en cada respuesta con ese código que no tenga ejemplo propio. Un ejemplo
  propio siempre gana.
- **Motivo**: FR-015/FR-016 con ~135 ejemplos propios en lugar de ~260; los genéricos son idénticos
  en todas las operaciones.
- **Valores**: fechas fijas en ISO-8601 (FR-019); IDs de la semilla (`5eed0000-…`) o, para
  recursos que crea el propio ejemplo, el prefijo reservado **`ea000000-EEEE-4000-8000-NNNNNNNNNNNN`**
  (mismos códigos de entidad que la semilla), que nunca existe en la semilla; tokens como marcadores
  `<token-de-acceso>` y `<token-de-renovación>` (FR-018); pago con `tok_demo_aprobado` y
  `tok_declined`.

## R7. Recorridos guiados ejecutables

- **Decisión**: `walkthroughs.json` define cada recorrido como pasos `{operationId, example, status,
  capture, as}` (data-model §2). `WalkthroughsIT` (seed activada, contexto propio) ejecuta los pasos
  en orden con las peticiones de ejemplo y compara cada respuesta con su ejemplo:
  - **estado HTTP** igual;
  - **forma**: la respuesta cumple el esquema (R8);
  - **datos**: cada valor del ejemplo es igual al real, salvo los **volátiles**: campos con
    `format: date-time`/`date` y los capturados;
  - **encadenamiento**: `capture` guarda el valor real de un puntero JSON; el runner sustituye el
    valor del ejemplo por el real en las rutas, cabeceras y cuerpos de los pasos siguientes. Si un
    paso usa un valor que ningún paso anterior devolvió en su ejemplo, falla (FR-017).
  - `as` indica la cuenta (`anónimo`, una cuenta de la semilla o la registrada en el recorrido); el
    token se obtiene con el paso de login del propio recorrido.
- **Recorridos** (FR-022): `registro-e-inicio-de-sesion`, `explorar-catalogo`,
  `carrito-y-compra` (carrito → checkout → pago simulado → consulta de la orden), `resenas`,
  `lista-de-deseos-y-alertas`.
- **Contexto propio**: el contenedor de PostgreSQL es un bean por contexto; `WalkthroughsIT` declara
  propiedades distintas de `SeedDataIT` para no compartir la base que muta (registro, orden, stock).
- **Alternativas descartadas**:
  - Solo validar contra esquema y semilla: descartado en `/speckit-clarify` (Q5).
  - Colección Postman/Newman o Schemathesis: herramienta nueva y otra fuente de ejemplos.

## R8. Validación de ejemplos y de completitud

- **Decisión**:
  - **Esquema** (FR-026): `com.networknt:json-schema-validator` 2.x (test) con el dialecto
    OpenAPI 3.1 (`Dialects.getOpenApi31()`), resolviendo `#/components/schemas/X` contra el propio
    `docs/api/openapi.json`. ADR-012.
  - **Completitud** (FR-014, FR-015, FR-016, FR-027), **alcance** (FR-013, FR-023), **infraestructura**
    (FR-024), **secretos** (FR-028) y **deprecación** (FR-012) sobre la proyección pública: test
    unitario `PublicContractTests`, sin Spring ni base de datos.
  - **Semilla** (FR-029, FR-020): `ApiExamplesSeedIT` con la semilla cargada: todo UUID `5eed0000-…`
    y todo correo de la semilla citados en ejemplos existen; los UUID que no son de la semilla usan el
    prefijo reservado; cada listado con parámetros de ejemplo devuelve al menos un elemento; y cada
    ejemplo de éxito de una operación anónima `GET` se reproduce y coincide con la regla de R7.
- **Reglas de secretos** (FR-028), con el ejemplo y el patrón en el mensaje:
  - token firmado: `[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+` con el primer segmento
    decodificable como JSON (cabecera JOSE), para no confundir con versiones o nombres de archivo;
  - bloque PEM: `-----BEGIN [A-Z ]+-----`;
  - tarjeta: secuencia de 13–19 dígitos que pasa Luhn, **excluyendo ISBN-13 válidos** (prefijo
    978/979 y dígito de control ISBN): el catálogo publica ISBN de 13 dígitos y ~1 de cada 10
    pasaría Luhn por azar. No hay números de prueba admitidos: la pasarela simulada usa tokens;
  - correo: dominio fuera de `mangateca.com`, `example.com`, `example.org`, `example.net`,
    `*.example`, `*.test`;
  - clave o secreto: prefijos conocidos (`AKIA`, `sk_live_`, `sk_test_`, `ghp_`, `github_pat_`,
    `xox[abprs]-`) o propiedad llamada `apiKey`, `api_key`, `secret`, `clientSecret` con un valor
    que no sea un marcador `<…>`.
- **Alternativas descartadas**:
  - Deserializar cada ejemplo en el DTO con Jackson estricto: valida tipos Java, no el esquema
    publicado (`required`, `maxLength`, `enum`, `format`).
  - Escribir un validador propio de JSON Schema: reimplementa 2020-12 con más riesgo.
  - `swagger-request-validator` (Atlassian): orientado a OpenAPI 3.0.

## R9. Publicación, versionado e incompatibilidades

- **Decisión**:
  - **Paso explícito** (FR-006): `scripts/publish-api-docs.sh X.Y.Z` (1) comprueba árbol limpio y
    formato `MAYOR.MENOR.PARCHE` con `MAYOR = 1`; (2) ejecuta `./mvnw verify`; (3) si pasa, ejecuta
    `PublishApiDocsIT` (habilitado solo con `-Dmangateca.apidocs.publish=X.Y.Z`), que escribe la
    versión; (4) muestra los archivos para el commit. Si algo falla no queda nada escrito (el IT
    escribe en un directorio temporal y lo mueve al final).
  - **Comparación** (FR-010): **oasdiff** en un contenedor de Testcontainers (`tufin/oasdiff`,
    etiqueta fija ≥ v1.15.0, primera con OpenAPI 3.1 estable). `changelog --format json` entre la
    última versión publicada y la nueva. **Incompatible** = nivel `ERR` **más** las reglas que la
    spec exige y oasdiff no marca como `ERR` por defecto: retirar una operación aunque esté deprecada
    (FR-012), añadir seguridad a una operación anónima y añadir o cambiar un rol en el requisito de
    seguridad (R15). La lista exacta de IDs de regla se fija con `oasdiff checks` al implementar y la
    prueban los fixtures de SC-005; si ninguna regla de oasdiff detecta el cambio de rol, `Oasdiff.java`
    añade una comparación propia de los roles de `security` por operación.
  - **Reconocimiento** (FR-011): `docs/api/acknowledgements/X.Y.Z.md`, en el formato de líneas de
    `--err-ignore` de oasdiff (`MÉTODO /ruta descripción del cambio`) más el motivo. Un cambio
    incompatible sin línea que lo reconozca detiene la publicación; los reconocidos se listan en el
    registro de cambios.
  - **Registro de cambios** (FR-009): `changelog.md` y `changelog.html` por versión, generados desde
    el JSON de oasdiff, con secciones Añadido, Modificado, Deprecado, Retirado e Incompatible
    (reconocidos). Títulos en español; el texto de cada cambio usa `--lang es` si la versión fijada
    lo acepta en `changelog` (oasdiff documenta `es` para las descripciones de reglas); si no, se
    muestra la operación y el ID de regla. Primera versión: "Versión inicial", sin comparación.
  - **Inmutabilidad** (FR-008): `docs/api/published/index.json` guarda por versión fecha, `sha256` del
    contrato y del registro de cambios, y cuál es la vigente. `PublishedVersionsTests` falla si un
    archivo publicado no coincide con su hash, falta una versión, se repite un identificador o la
    vigente no es la mayor. El publicador rechaza un identificador existente o no mayor que el último.
  - **Deprecación** (FR-012): `deprecated: true` + extensiones `x-deprecated-since` (versión) y
    `x-replaced-by` (`operationId` alternativo), puestas con `@Operation(deprecated = true,
    extensions = …)`. `PublicContractTests` exige ambas en toda operación deprecada; oasdiff detecta
    la retirada sin deprecación previa (`api-removed-without-deprecation`).
- **Motivo**: oasdiff cubre todas las categorías de FR-010 (operación, campo y parámetro retirados;
  opcional→obligatorio; límites, formato, `enum`; tipo; seguridad), con salida JSON y archivo de
  excepciones; correrlo con Testcontainers fija la versión sin instalar nada (Docker ya es requisito
  de la verificación).
- **Alternativas descartadas**:
  - Comparador propio en Java: decenas de reglas que oasdiff ya mantiene y prueba.
  - `openapi-diff` (OpenAPITools, Java): no detecta varias reglas de estrechamiento y su soporte de
    3.1 es parcial.
  - Publicar desde CI al crear una etiqueta: CI no ejecuta tests (ADR-008) y la publicación quedaría
    sin la verificación completa.
  - Versión del contrato tomada de `pom.xml`: el proyecto no tiene versiones de lanzamiento y
    `0.0.1-SNAPSHOT` no puede publicarse (FR-007); el mantenedor la fija al publicar.

## R10. Registro de cambios incompatibles: prueba (SC-005)

- **Decisión**: `ApiCompatibilityIT` ejecuta la misma comparación sobre fixtures pequeños en
  `src/test/resources/apidocs/compatibility/`: base, y una revisión por caso de FR-010 (operación
  retirada, campo de respuesta retirado, parámetro renombrado, parámetro opcional→obligatorio, campo
  de petición opcional→obligatorio, `maxLength` reducido, `enum` estrechado, `format` cambiado, tipo
  cambiado, operación anónima que exige token, operación que pasa a exigir otro rol, operación retirada
  tras deprecarse). Cada una debe salir incompatible; una revisión que solo añade una operación debe
  salir compatible.
- **Motivo**: demuestra en la verificación habitual que la clasificación cubre la spec, sin esperar a
  una segunda versión real.

## R11. Despliegue del sitio

- **Decisión**: `api-docs.yml` se ejecuta en `push` a `main` con cambios en `docs/api/published/**`
  o `docs/api/site/**`, y manualmente. Pasos: checkout; Java 25; versión del webjar leída con
  `./mvnw -q help:evaluate -Dexpression=swagger-ui.version -DforceStdout` (Maven no sustituye
  propiedades del `pom.xml` en la línea de comandos) y `./mvnw -B dependency:copy` de ese artefacto;
  extracción de `META-INF/resources/webjars/swagger-ui/`; `sha256sum -c` de los tres archivos de cada
  versión contra `index.json` (integridad sin Docker); ensamblado de `_site/`
  (`docs/api/site/*` + `published/` + Swagger UI); `upload-pages-artifact` y `deploy-pages`.
  Permisos mínimos (`contents: read`, `pages: write`, `id-token: write`); acciones fijadas por SHA
  como en `dependency-scan.yml`. Sin secretos.
- **Activación única**: el mantenedor habilita Pages con origen "GitHub Actions" en la configuración
  del repositorio (documentado en `docs/api-docs.md`).
- **Versión inexistente** (FR-004): `version.html?v=…` y `404.html` leen `index.json` y muestran
  "La versión X no está publicada" con la lista de versiones. `404.html` se sirve en cualquier
  profundidad de ruta, así que usa rutas absolutas con la base `/mangateca-backend/`.

## R12. Guía general (FR-021)

- **Decisión**: `guide.md` cubre autenticación (login, `Authorization: Bearer`, duración ~15 min,
  renovación con cookie `HttpOnly`), paginación (`page`, `size`, máximo 100), Problem Details y
  `type` URN, límites (10/min en autenticación, 120/min general, 429 + `Retry-After`),
  `X-Request-Id`, CORS (solo orígenes configurados; cookies con `credentials: include`) y datos de
  demostración (cuentas, contraseña común, prefijos de ID, entorno con la semilla, `tok_declined`).
- **Motivo**: textos en español (supuesto de la spec); los valores se toman de la configuración y
  del código actuales.

## R13. Semilla

- **Decisión**: **sin cambios** en `db/seed/` ni en `docs/seed-data.md` (la feature no añade
  entidades, estados ni migraciones). `docs/seed-data.md` añade solo una nota: cambiar la semilla
  exige alinear los ejemplos (FR-029, FR-032). La verificación con la semilla completa (`SeedDataIT`)
  MUST pasar antes del commit.

## R14. Orden de implementación

1. `operationId` estables (R5), roles en el contrato (R15) y proyección + tests de alcance (R4).
2. Customizer, formato de ejemplos, validación de esquema y completitud (R3, R6, R8).
3. Descripciones y ejemplos por área (13 áreas; se pueden repartir).
4. Guía y recorridos + `WalkthroughsIT` + `ApiExamplesSeedIT` (R7, R12).
5. Publicador, oasdiff, fixtures de compatibilidad, índice e inmutabilidad (R9, R10).
6. Sitio, workflow, documentación (R2, R11, FR-032); verificación final y revisión **antes** de
   publicar `1.0.0` (inmutable, FR-008); prueba de integrador (SC-001).

## R15. Roles en el contrato

- **Decisión**: cada operación no anónima del contrato público (33) declara su rol en el requisito de
  seguridad con
  `@SecurityRequirement(name = "bearerAuth", scopes = "<ROL>")` en el controlador; si admite varios
  roles, un requisito por rol (alternativas). El contrato queda `security: [{"bearerAuth": ["CUSTOMER"]}]`.
  El rol se toma de `SecurityConfiguration` (`/api/v1/carts/**`, `/api/v1/orders/**` → `CUSTOMER`;
  `/api/v1/users/**` → `CUSTOMER` o `ADMIN`) y del `@PreAuthorize` del servicio que llama el controlador.
  Las de administración siguen heredando `bearerAuth`. `OpenApiContractIT` (011) hoy exige que una
  operación no anónima no declare `security` propio: esa aserción pasa a admitir `bearerAuth` con roles
  `CUSTOMER`/`ADMIN` y el resto no cambia.
- **Motivo**: FR-010 exige detectar "exigir un rol a una operación que antes no lo exigía" y FR-014 pide el
  requisito de rol en cada operación; hoy el contrato solo declara `bearerAuth` sin roles, así que ni oasdiff
  ni la verificación pueden verlo. OpenAPI 3.1 admite nombres de rol en el requisito de seguridad de
  esquemas que no son `oauth2`/`openIdConnect`. Se hace antes de `1.0.0`, junto con R5.
- **Alternativas descartadas**:
  - Extensión propia `x-required-role`: oasdiff no la compara y exige una regla propia siempre.
  - Acotar FR-010 quitando el caso de rol: deja sin detectar un cambio que rompe clientes.
  - Rol solo en la descripción: no es verificable.
