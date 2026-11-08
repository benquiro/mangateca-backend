# Research: Catalog Admin

**Feature**: `004-catalog-admin` | **Fecha**: 2026-11-07 | **Constitución**: v5.0.0

Fuentes: el código de las features 001–003, su `research.md` (en especial R3, R6, R8, R10, R12,
R14 y R15 de la 003) y una base PostgreSQL 18 temporal (`postgres:18`, la imagen de
`compose.yaml` y de Testcontainers) en la que se aplicaron V1–V3 y un borrador de V4 el
2026-11-07 (R2). El MCP de Context7 no está disponible en esta sesión: el comportamiento de
Spring Data, Hibernate y Spring Security que no se ha comprobado en ejecución se marca
**«verificar en implementación»** y tiene un test que lo cubre.

Esta feature cierra las decisiones que la 003 dejó para la 004: la fábrica de `Product` y las
invariantes de ≥ 1 autor/género (R14 de la 003), la relajación o no de los `NOT NULL` (R15 de la
003: **no** se relaja ninguno), las fábricas que sustituyen a la reflexión en los tests (R10 de la
003: **no** se sustituyen, ver R18) y la canonicalización ISBN-10/13 (R6 de la 003: sigue fuera de
alcance).

## R1. Estados de publicación y transiciones

- **Decision**: `PublicationStatus` pasa a `DRAFT, PUBLISHED, UNPUBLISHED` con un método
  `boolean canTransitionTo(PublicationStatus target)` implementado con `switch`:
  `DRAFT → PUBLISHED`, `PUBLISHED → UNPUBLISHED`, `UNPUBLISHED → PUBLISHED`; cualquier otra
  (incluida la misma) es `false`. Nada vuelve a `DRAFT` (FR-014).
- `Product.publish(Clock)` y `Product.unpublish(Clock)` comprueban `canTransitionTo` y lanzan
  `IllegalStateException` si no se cumple: el dominio no permite un estado inválido (II).
- `ProductAdminService.changeStatus` comprueba la transición **antes** de llamar al dominio y
  lanza `StatusTransitionNotAllowedException` (409). Pedir `DRAFT` siempre es 409. Así la
  excepción del dominio solo puede saltar por un error de programación (500), nunca por una
  petición.
- **Rationale**: tres estados y tres transiciones caben en un `switch`; el patrón State añadiría
  una clase por estado sin eliminar complejidad (VII, «nativo antes que patrón»).
- **Alternatives considered**: patrón State (rechazado por VII); una excepción de dominio propia
  que la capa web traduzca a 409 (obligaría a que `domain` conozca HTTP o a un handler nuevo en
  `platform`; la comprobación previa en el servicio es más simple); `EnumSet` de destinos por
  estado (equivalente, menos legible que el `switch`).

## R2. Migración `V4__catalog_admin.sql`

- **Nombres reales confirmados** con `information_schema.table_constraints` sobre V1–V3 aplicadas
  en `postgres:18`:

  | Restricción | Tipo | Origen |
  |-------------|------|--------|
  | `products_status_check` | CHECK | inline sin nombre en V3; nombre por defecto de PostgreSQL |
  | `products_isbn_uk` | UNIQUE | V3 |
  | `products_series_volume_uk` | UNIQUE | V3 |
  | `products_publisher_id_fkey` | FK → `publishers` | inline en V3 |
  | `products_series_id_fkey` | FK → `series` | inline en V3 |
  | `product_authors_author_id_fkey` | FK → `authors` | inline en V3 |
  | `product_genres_genre_id_fkey` | FK → `genres` | inline en V3 |
  | `product_authors_product_id_fkey`, `product_genres_product_id_fkey` | FK → `products` `ON DELETE CASCADE` | inline en V3 |

  El borrador de V4 se ejecutó sobre esa base con un producto `PUBLISHED` y otro `UNPUBLISHED`:
  la conversión, los `CHECK` y los índices únicos funcionaron; el texto de cada error de
  PostgreSQL nombra la restricción (y **incluye el valor**, por eso nunca se expone, R8). Un test
  de migración lo repite con Testcontainers (Testing, plan.md).

- **Decision** (orden de sentencias; DDL completo en [data-model.md](data-model.md) §2):
  1. `DROP CONSTRAINT products_status_check`.
  2. `UPDATE products SET status = 'DRAFT' WHERE status = 'UNPUBLISHED'` (Clarifications de la
     spec: los no publicados existentes pasan a BORRADOR).
  3. `ADD CONSTRAINT products_status_ck CHECK (status IN ('DRAFT','PUBLISHED','UNPUBLISHED'))`.
     `VARCHAR(12)` ya admite `'DRAFT'`.
  4. `version BIGINT NOT NULL DEFAULT 0`.
  5. `updated_at TIMESTAMPTZ`, relleno con `created_at`, después `SET NOT NULL`.
  6. `first_published_at TIMESTAMPTZ NULL`, relleno con `created_at` **solo en las filas
     `PUBLISHED`**, y `CONSTRAINT products_first_published_ck CHECK ((status = 'DRAFT') =
     (first_published_at IS NULL))`.
  7. `DROP INDEX products_pub_created_idx` y `CREATE INDEX products_pub_first_published_idx ON
     products (first_published_at, id) WHERE status = 'PUBLISHED'`.
  8. `CREATE UNIQUE INDEX {genres|publishers|series}_name_normalized_uk ON … (catalog_normalize(name))`.
- **Matiz sobre «rellenar `first_published_at` con `created_at` en las filas existentes»**: se
  rellena solo en las publicadas. Las que pasan a `DRAFT` deben quedar sin fecha por la
  clarificación de la spec, y el `CHECK` del paso 6 lo exige; rellenarlas haría fallar la propia
  migración.
- **Sin cambios** en FKs: las de clasificaciones son `NO ACTION` y las de `product_authors` /
  `product_genres` hacia `products` son `ON DELETE CASCADE`. Eso ya cubre FR-004 (una
  clasificación referenciada no se puede borrar, en cualquier estado del producto) y FR-020
  (borrar un producto borra sus filas intermedias y no toca las clasificaciones).
- **Sin índices para el listado administrativo** (R12 de la 003, VII): el admin ordena por
  `created_at` sin índice; con ~10.000 filas un `Sort` en memoria de PostgreSQL basta y no hay
  objetivo de rendimiento para el panel.
- **Autores sin unicidad** (FR-003).
- **Riesgo**: si la BD de desarrollo ya tiene nombres duplicados tras normalizar, el `CREATE
  UNIQUE INDEX` falla y Flyway deja V4 sin aplicar. La consulta de detección está en
  [quickstart.md](quickstart.md) §1. En producción no hay datos (Assumptions).
- **Alternatives considered**: `ALTER … DROP CONSTRAINT IF EXISTS` (oculta un nombre
  equivocado; se prefiere que falle); restricción `UNIQUE` en una columna generada normalizada
  (duplica datos; R2 de la 003 ya descartó columnas generadas); `CHECK` diferido o trigger para
  ≥ 1 autor/género (R14 de la 003: se sigue garantizando en el dominio).

## R3. Fechas de producto

- **Decision**: `createdAt`, `updatedAt` y `firstPublishedAt` los fija el dominio con el `Clock`
  que recibe cada método (`Product.create(data, clock)`, `replace(data, clock)`,
  `publish(clock)`, `unpublish(clock)`), igual que `User.register(…, Clock)` de la 002. Toda
  modificación (edición o cambio de estado) actualiza `updatedAt` (FR-013). `publish` fija
  `firstPublishedAt` solo si es `null` (FR-015).
- El servicio inyecta el bean `java.time.Clock` existente (`IdentitySecurityConfiguration`)
  **por tipo**; no se declara otro. Es un tipo de la JDK, no un tipo de `identity`, así que
  Modulith no ve dependencia entre módulos.
- **Alternatives considered**: `@CreationTimestamp` / `@UpdateTimestamp` de Hibernate (no
  usan el `Clock` inyectado, así que los tests no pueden fijar el tiempo); auditoría de Spring
  Data (`@CreatedDate`, `@EnableJpaAuditing`: configuración global para tres campos).

## R4. Concurrencia optimista (FR-011, FR-017, SC-002)

- **Decision**:
  1. `Product` lleva `@Version private @Nullable Long version` (tipo envoltorio, `null` antes
     del primer `persist`). Hibernate añade `AND version = ?` a cada `UPDATE`/`DELETE` y la
     incrementa.
  2. **Comparación explícita**: el servicio carga el producto y, si `request.version` ≠
     `product.getVersion()`, lanza `StaleProductVersionException` (409) sin tocar nada. Cargar y
     modificar no basta: Hibernate compara con la versión **que él cargó**, no con la que el
     cliente leyó hace minutos.
  3. **Carrera entre dos transacciones** (las dos pasan el paso 2): la segunda en hacer `flush`
     recibe `ObjectOptimisticLockingFailureException`. El servicio llama a
     `saveAndFlush`/`flush` **dentro** del método, en un `try`, y la traduce al mismo 409. Sin
     `flush` explícito la excepción saltaría en el `commit`, fuera del método, y llegaría como
     500.
  4. La versión viaja en el cuerpo (`PUT`) o en el parámetro de consulta `version` (`DELETE`,
     R5). CORS solo permite `Authorization` y `Content-Type` y no expone cabeceras, así que no
     se usa `If-Match` ni `ETag`.
  5. Orden de comprobaciones en edición, cambio de estado y eliminación: cuerpo (MVC) → existe
     (404) → versión (409) → resto de reglas.
- **Por qué `Long` y no `long`**: Spring Data decide `persist` o `merge` en `save()` según
  `isNew`. Con versión envoltorio, `isNew` = `version == null`; con primitiva, cae a «id nulo»,
  y como el UUID lo asigna la fábrica, haría `merge` (un `SELECT` extra y ningún error útil).
  **Verificar en implementación** con el contador de sentencias del IT de creación.
- **Cuándo cambia la versión**: Hibernate solo incrementa si la entidad está sucia. `replace`
  siempre cambia `updatedAt`, así que toda edición aceptada produce una versión nueva (US3
  escenario 3), salvo que el `Clock` devuelva exactamente el mismo instante y los datos no
  cambien (solo posible con un reloj fijo en tests). Un cambio en `authors` o `genres` también
  incrementa la versión del propietario (comportamiento por defecto de Hibernate para
  colecciones; **verificar en implementación**).
- La versión que devuelve la respuesta es la posterior al `flush`, porque el mapeo a DTO ocurre
  después de que el servicio retorna.
- **Alternatives considered**: `If-Match`/`ETag` (bloqueados por CORS, ver arriba);
  `@Lock(PESSIMISTIC_WRITE)` (bloquea filas y no detecta la versión vieja del cliente);
  confiar solo en `@Version` sin comparar (no cumple US3 escenario 1).

## R5. Eliminar con versión: parámetro de consulta

- **Decision**: `DELETE /api/v1/admin/products/{id}?version=N`. El parámetro se enlaza con
  `@Valid @ModelAttribute AdminVersionParam(@NotNull @PositiveOrZero Long version)`, de modo que
  omitirlo produce `MethodArgumentNotValidException` → 400 con `errors: [{field: "version"}]`
  (Edge Cases: «Eliminar sin enviar la versión: error de validación»).
- **Rationale**: un cuerpo en `DELETE` no tiene semántica definida (RFC 9110 §9.3.5) y algunos
  intermediarios lo descartan. Un parámetro de consulta no es una cabecera, así que respeta la
  restricción de CORS y la Assumption de la spec (lo que se excluye son las cabeceras).
- **Alternatives considered**: cuerpo JSON en `DELETE` (riesgo de intermediarios);
  `@RequestParam Long version` (omitirlo da `MissingServletRequestParameterException`, que el
  handler responde sin `errors` y no cumpliría FR-022); `If-Match` (CORS).

## R6. Dominio de `Product`: fábrica, reemplazo y parámetro de datos

- **Decision**:
  - Record de dominio `ProductData(type, title, synopsis, Set<Author> authors, Publisher
    publisher, Set<Genre> genres, @Nullable Isbn isbn, language, int pageCount, LocalDate
    publicationDate, Money price, String coverUrl, @Nullable Series series, @Nullable Integer
    volumeNumber)`. Es un portador de valores sin lógica.
  - `Product.create(ProductData, Clock)`: `UUID.randomUUID()`, estado `DRAFT`, `createdAt =
    updatedAt = clock.instant()`, `firstPublishedAt = null`, `version = null`.
  - `product.replace(ProductData, Clock)`: reemplaza todos los datos y actualiza `updatedAt`.
  - Ambos pasan por un único `private void apply(ProductData)` que valida **todas** las reglas de
    FR-007 y lanza `IllegalArgumentException`: título no vacío ≤ 300, sinopsis no vacía, idioma no
    vacío ≤ 35, páginas > 0, ≥ 1 autor, ≥ 1 género, editorial no nula, portada que cumple
    `COVER_URL_PATTERN` (`https`) y ≤ 2048, serie y volumen juntos con volumen > 0. Precio e ISBN
    ya los garantizan `Money` e `Isbn` (R6 de la 003).
  - Las colecciones se reemplazan con `clear()` + `addAll()` sobre los `Set` gestionados.
  - `boolean isDeletable()`: `status == DRAFT`.
- **Una sola fuente de límites**: los límites y la expresión de la portada son constantes
  públicas de `Product` (`TITLE_MAX_LENGTH = 300`, `LANGUAGE_MAX_LENGTH = 35`,
  `COVER_URL_MAX_LENGTH = 2048`, `COVER_URL_REGEX`) que los DTO reutilizan en `@Size(max = …)` y
  `@Pattern(regexp = …)`. Así lo que pasa Bean Validation siempre pasa el dominio y la excepción
  del dominio solo puede saltar por un error de programación.
- **Rationale**: II exige que un `Product` inválido no pueda existir; la Bean Validation de los
  DTO es solo la primera barrera (Higiene Operacional) y produce los mensajes por campo.
- **Trade-off (VII)**:
  - *Problema*: 14 datos de entrada compartidos por creación y reemplazo.
  - *Alternativa descartada*: 14 parámetros en `create` y otros 14 en `replace`, fáciles de
    confundir (varios `String` seguidos).
  - *Costo*: un record más en `domain`.
- **Alternatives considered**: validar en el constructor compacto de `ProductData` (dejaría la
  invariante fuera de `Product`, que es quien debe protegerla); un *builder* (más código para el
  mismo resultado).

## R7. Clasificaciones: fábricas, renombrado y unicidad

- **Decision**:
  - `Author.create(name)`, `Genre.create(name)`, `Publisher.create(name)`,
    `Series.create(name, description)`; `rename(name)` en las cuatro y `describe(description)`
    en `Series` (el `PUT` de serie llama a ambos).
  - El nombre se **recorta** (`strip()`) y debe quedar no vacío y con longitud ≤ máximo (100 en
    géneros, 200 en el resto; FR-001). La descripción de serie se exige no vacía.
  - Un helper de dominio package-private `ClassificationNames.require(String, int max)` evita
    repetir la misma comprobación en cuatro entidades.
  - El recorte tiene que hacerse en el dominio: la prueba de V4 mostró que `' ACCION'` **no**
    choca con `'Acción'` en el índice, porque `catalog_normalize` no recorta.
- **Unicidad (FR-003)**: `GenreRepository`, `PublisherRepository` y `SeriesRepository` añaden
  `existsByNormalizedName(String name, UUID excludedId)` con `@Query` JPQL `select count(x) > 0
  from Genre x where function('catalog_normalize', x.name) = function('catalog_normalize',
  :name) and x.id <> :excludedId`. Al crear se pasa el id recién generado; al renombrar, el
  propio id, de modo que renombrar «acción» → «Acción» se acepta (Edge Cases). La consulta usa
  el índice único nuevo. **Verificar en implementación** que Hibernate 7 traduzca
  `function('catalog_normalize', …)` (ya se usa `cb.function` con la misma función en la 003).
- **Persistencia**: las clasificaciones no tienen versión (Clarifications), así que `save()` de
  una entidad nueva con UUID asignado hace `merge` (un `SELECT` previo). Se acepta: son tablas
  pequeñas y es una sola sentencia extra. El servicio usa siempre el valor devuelto por `save`.
- **Alternatives considered**: `Persistable<UUID>` para forzar `persist` (más código por cuatro
  entidades para ahorrar un `SELECT`); normalizar en Java y guardar una columna normalizada
  (descartado en R2 de la 003).

## R8. Errores: tipos de problema, traducción por restricción y 400 de referencias

- **Decision**: siete subclases de `ErrorResponseException` en `catalog.application`, con el
  patrón de `EmailAlreadyInUseException`: estado 409, `type` URN propio y `detail` constante sin
  valores del usuario. `GlobalExceptionHandler` ya conserva `type` y `detail` de los tipos
  propios (`customType`) y normaliza `title` e `instance`; **no se modifica**.

  | Clase | `type` | `detail` |
  |-------|--------|----------|
  | `IsbnAlreadyInUseException` | `urn:mangateca:problem:isbn-already-in-use` | El ISBN ya está en uso. |
  | `VolumeAlreadyInUseException` | `urn:mangateca:problem:volume-already-in-use` | El número de volumen ya está en uso en la serie. |
  | `ClassificationNameAlreadyInUseException` | `urn:mangateca:problem:classification-name-already-in-use` | Ya existe una clasificación con ese nombre. |
  | `ClassificationInUseException` | `urn:mangateca:problem:classification-in-use` | La clasificación está en uso por algún producto. |
  | `StatusTransitionNotAllowedException` | `urn:mangateca:problem:status-transition-not-allowed` | El cambio de estado no está permitido. |
  | `ProductNotDeletableException` | `urn:mangateca:problem:product-not-deletable` | Solo se pueden eliminar productos en borrador. |
  | `StaleProductVersionException` | `urn:mangateca:problem:stale-version` | El producto cambió desde la última lectura. |

  El texto exacto puede ajustarse en implementación; el contrato fija `type` y estado.
- **Comprobación previa con consultas** y **respaldo ante carreras**: el servicio comprueba cada
  regla con una consulta y, además, hace `saveAndFlush`/`flush` dentro de un `try` que captura
  `DataIntegrityViolationException` y la traduce por **nombre de restricción**, recorriendo la
  cadena de causas hasta `org.hibernate.exception.ConstraintViolationException.getConstraintName()`
  sin leer mensajes (contienen valores). Es el patrón de
  `AuthenticationService.violatesEmailUniqueIndex`, generalizado en un helper package-private
  `ConstraintNames.of(DataIntegrityViolationException) → Optional<String>`.

  | Restricción | Contexto | Respuesta |
  |-------------|----------|-----------|
  | `products_isbn_uk` | crear / editar producto | 409 `isbn-already-in-use` |
  | `products_series_volume_uk` | crear / editar producto | 409 `volume-already-in-use` |
  | `genres_name_normalized_uk`, `publishers_name_normalized_uk`, `series_name_normalized_uk` | crear / renombrar | 409 `classification-name-already-in-use` |
  | `products_publisher_id_fkey`, `products_series_id_fkey`, `product_authors_author_id_fkey`, `product_genres_genre_id_fkey` | crear / editar producto (la clasificación se borró entre la comprobación y el `INSERT`) | 400 de referencia inexistente (campo según la FK) |
  | las mismas cuatro FK | eliminar clasificación (otro admin la asignó entre la comprobación y el `DELETE`) | 409 `classification-in-use` |
  | cualquier otra | — | se relanza (500): es un error de programación, p. ej. un `CHECK` que el dominio debía impedir |

  `ObjectOptimisticLockingFailureException` se traduce a `StaleProductVersionException` (R4).
- **Referencia inexistente (FR-008)**: `UnknownReferenceException extends ErrorResponseException`
  con estado 400, `type` `about:blank`, `detail` «La petición contiene campos inválidos.» (el
  mismo texto que usa el handler para validación) y la propiedad `errors` con un elemento por
  campo afectado (`authorIds`, `genreIds`, `publisherId`, `seriesId`) y un mensaje constante.
  Como el `type` no es propio, el handler normaliza `title` e `instance` y, al existir `errors`,
  conserva el `detail`: la respuesta es indistinguible de un 400 de Bean Validation. El elemento
  de `errors` es un record local de `catalog` con la misma forma `{field, message}`; no se usa
  `GlobalExceptionHandler.FieldErrorItem` para no depender de un tipo interno de `platform`
  (Principio I).
- **404**: `CatalogNotFoundException` existente para producto y clasificación inexistentes.
- **Valores de enum desconocidos en el cuerpo** (`"type": "XYZ"`, `"status": "FOO"`): Jackson
  falla al leer el cuerpo → `HttpMessageNotReadableException` → 400 genérico sin `errors`
  (comportamiento actual del handler). Es un error de formato, no de validación de campo; se
  acepta y se documenta en el contrato. Cambiarlo exigiría tocar el handler de `platform`.
- **Alternatives considered**: una única `CatalogConflictException` con un `enum` de motivos
  (menos clases, pero el requisito pide una subclase por conflicto y cada una es trivial); un
  `@ExceptionHandler` propio en `catalog` (segundo advice; IV exige uno solo).

## R9. Seguridad del espacio `/api/v1/admin/**`

- **Decision**:
  - `platform.security.SecurityConfiguration`: añadir `.requestMatchers("/api/v1/admin/**")
    .hasRole("ADMIN")` antes de `.anyRequest().authenticated()` en la cadena por defecto.
  - `@PreAuthorize("hasRole('ADMIN')")` a nivel de clase en `ProductAdminService` y
    `ClassificationAdminService` (V: autorización reforzada a nivel de método).
    `@EnableMethodSecurity` ya está activo en `SecurityConfiguration`.
  - `CatalogSecurityConfiguration` **no cambia**: sus rutas son exactas (`/api/v1/products`,
    `/api/v1/products/*`, …) y ninguna coincide con `/api/v1/admin/…`.
- **Rationale**:
  - Es una **convención transversal del espacio de nombres**, no una ruta de `catalog`: las
    features 008, 010 y 011 pondrán sus operaciones administrativas bajo el mismo prefijo y
    heredarán la regla. No contradice R8 de la 003, que evitaba que `platform` conociera rutas
    concretas de `catalog` (`/api/v1/products`); `platform` sigue sin conocer ninguna.
  - **403 antes que la validación del cuerpo (FR-021)**: la autorización de la cadena se
    evalúa en el filtro de seguridad, antes del `DispatcherServlet`; el cuerpo de un CUSTOMER
    nunca se lee ni se valida. Con solo `@PreAuthorize`, la validación `@Valid` del controlador
    se ejecutaría primero y un cuerpo inválido daría 400.
  - Sin token: 401 por el `ProblemDetailsAuthenticationEntryPoint` existente.
  - `hasRole("ADMIN")` espera la autoridad `ROLE_ADMIN`, que es la que produce el
    `JwtAuthenticationConverter` existente (prefijo `ROLE_` sobre el claim `roles`).
- **Alternatives considered**: una cadena `@Order` propia en `catalog` para `/api/v1/admin/**`
  (cada módulo futuro repetiría la misma cadena); solo `@PreAuthorize` (rompe FR-021 por el orden
  de evaluación).

## R10. Búsqueda compartida entre catálogo público y listado administrativo

- **Decision**:
  - `ProductSpecifications` añade `matching(ProductSearchCriteria)`: texto + tipo + género +
    autor + editorial + serie + precio, **sin** filtro de estado. `from(criteria)` se mantiene con
    el mismo comportamiento y pasa a ser `published().and(matching(criteria))`. Se añade
    `hasStatus(@Nullable PublicationStatus)` (neutro si es `null`). No se duplica
    `matchesText` ni los `EXISTS`.
  - Se mantiene el nombre `from` para el público: `ProductSearchIT` lo usa directamente y su
    semántica no cambia.
  - El flujo en dos pasos de R3 de la 003 (página de IDs + carga con `@EntityGraph` + reordenar)
    se mueve tal cual de `ProductQueryService.search` a un método `default Page<Product>
    findPage(Specification<Product>, Pageable)` de `ProductRepository`.
    `ProductQueryService.search` pasa a ser `findPage(ProductSpecifications.from(criteria),
    pageable)` y `volumes` no cambia. El admin llama a
    `findPage(matching(criteria).and(hasStatus(status)), pageable)`.
- **Trade-off (VII)**:
  - *Problema*: dos servicios (público y admin) necesitan el mismo flujo de 3 sentencias que
    evita la paginación en memoria; duplicarlo son ~12 líneas que deben evolucionar juntas.
  - *Alternativa simple descartada 1*: que `ProductAdminService` llame a `ProductQueryService`
    (acopla un servicio con `@PreAuthorize` a uno anónimo y mezcla dos razones de cambio).
  - *Alternativa descartada 2*: copiar el flujo en el admin (dos copias de la misma
    optimización).
  - *Costo*: un método `default` con lógica en una interfaz de Spring Data. Es la única.
- `ProductQueryService.search` y `volumes` se comportan igual: misma especificación, mismo orden,
  mismo número de sentencias (`ProductQueryServiceIT` lo cuenta y no cambia).

## R11. Orden: `createdAt` en público y en admin

- **Decision** (opción B, confirmada el 2026-11-07):
  - `ProductSearchRequest` **no cambia**: su mapa sigue siendo `"createdAt" → "createdAt"` y
    `toPageable()` construye el mismo `Pageable` que hoy. La clave de API no cambia (FR-023).
  - **Público**: `ProductQueryService.search` traduce la propiedad de orden `createdAt` a
    `firstPublishedAt` antes de consultar (método privado que reescribe solo esa propiedad y
    conserva sentido, desempate por `id` y el resto de claves). «Novedades» ordena así por la
    fecha de primera publicación (FR-015) con el índice parcial nuevo `(first_published_at, id)
    WHERE status = 'PUBLISHED'`. `volumes` pasa por `search` con orden `volumeNumber`, que la
    traducción no toca.
  - **Admin**: `ProductAdminService` recibe el `Pageable` de `toPageable()` sin traducir, así que
    `createdAt` ordena por la fecha de creación real (FR-018); los borradores no tienen fecha de
    primera publicación. Por defecto `createdAt,desc` (creados más recientemente primero).
  - Se reutiliza `ProductSearchRequest` tal cual en el listado admin: mismo `@Pattern`, mismos
    `@Min`/`@Max`, mismo `@ValidPriceRange`, mismos mensajes. El filtro `status` llega como
    `@RequestParam(required = false) PublicationStatus status` en el controlador admin; un valor
    desconocido es `MethodArgumentTypeMismatchException` → 400 con `errors: [{field: "status"}]`
    (handler de la 003).
- **Rationale**:
  - **SC-004 se cumple al pie de la letra**: `ProductControllerTests.java:168` afirma que el
    `Pageable` por defecto es `Sort.by(desc("createdAt"), desc("id"))`, y sigue siéndolo. La spec
    prevalece sobre el plan (Jerarquía Normativa), así que se descarta cambiar esa aserción.
  - Es también lo más simple: un único `toPageable()` sirve a público y admin, sin un segundo mapa.
  - La regla «novedades = primera publicación» es del catálogo público y queda en su servicio,
    junto a `ProductSpecifications.from` (que ya fija `published()`).
- **Trade-off (VII)**:
  - *Problema*: la misma clave de API significa dos fechas distintas según el listado.
  - *Alternativa descartada 1* (opción A): mapa `createdAt → firstPublishedAt` en
    `ProductSearchRequest` más `toAdminPageable()`. Obliga a cambiar la aserción de
    `ProductControllerTests:168` (incumple SC-004) y añade un mapa y un método al record público.
  - *Alternativa descartada 2*: un record admin copiado (11 componentes, 6 anotaciones y el
    validador de rango; dos copias que pueden divergir).
  - *Costo*: el `Pageable` que construye la capa web nombra `createdAt` y el servicio público lo
    reescribe; queda documentado en el Javadoc de `ProductQueryService.search` y lo cubre el test
    de orden de novedades (US4).
- `ProductQueryServiceIT` pasa `Sort.by(desc("createdAt"))` directamente al servicio y compara con
  `Product::getCreatedAt`; con `CatalogTestData` rellenando `first_published_at = created_at`
  sigue pasando sin cambios.

## R12. Series y clasificaciones en el admin

- **Decision**: el catálogo público sigue usando `findVisible` / `findVisibleById`. El admin usa
  `findById` y `findAll(Pageable)` heredados de `JpaRepository`, que incluyen clasificaciones sin
  productos o solo con productos no publicados (FR-002). Orden fijo `name ASC, id ASC` (como R5 de
  la 003). Sin nuevas consultas para eso.
- **«En uso» (FR-004)**: `ProductRepository` añade `existsByAuthorsId`, `existsByGenresId`,
  `existsByPublisherId` y `existsBySeriesId` (consultas derivadas). No filtran por estado.

## R13. Unicidad de ISBN y volumen (FR-009, FR-010)

- **Decision**: `ProductRepository.existsByIsbnAndIdNot(Isbn, UUID)` y
  `existsBySeriesIdAndVolumeNumberAndIdNot(UUID, Integer, UUID)`. Al crear, el `id` es el recién
  generado (no existe), así que la misma consulta sirve para crear y editar, y el producto no es
  duplicado de sí mismo (US3 escenario 4). El ISBN llega normalizado por `Isbn` (guiones y
  espacios fuera, Edge Cases) y se compara por cadena (limitación ISBN-10/13 aceptada).
- Respaldo ante carreras: `products_isbn_uk` y `products_series_volume_uk` (R8).

## R14. Referencias a clasificaciones (FR-008)

- **Decision**: el servicio deduplica los IDs recibidos (`LinkedHashSet`; Edge Cases: un autor
  repetido cuenta como uno), carga con `findAllById` y compara tamaños; la editorial y la serie
  con `findById`. Todos los campos que fallen se acumulan en una sola `UnknownReferenceException`.
  Se cargan entidades reales (no `getReferenceById`) porque el detalle de la respuesta se mapea
  después de la transacción (`open-in-view=false`) y un proxy sin inicializar fallaría.

## R15. DTO, mapper y validación de entrada

- **Decision**:
  - Entrada de producto: un record `AdminProductRequest` para `POST` y `PUT`, con `version`
    `@NotNull(groups = OnReplace.class)`. El controlador valida `POST` con `@Valid` y `PUT` con
    `@Validated({Default.class, OnReplace.class})`. En `POST` la versión se ignora.
  - Restricciones de clase propias: `@ValidIsbn` (campo; usa `Isbn.parse`) y
    `@ValidSeriesVolume` (clase; registra la violación en `seriesId` o `volumeNumber`, el que
    falte), con el patrón de `@ValidPriceRange`.
  - `AdminProductStatusRequest(@NotNull PublicationStatus status, @NotNull @PositiveOrZero Long
    version)`.
  - Clasificaciones: `AdminGenreRequest(@NotBlank @MaxStrippedLength(100) name)`,
    `AdminNameRequest(@NotBlank @MaxStrippedLength(200) name)` para autores y editoriales, y
    `AdminSeriesRequest(@NotBlank @MaxStrippedLength(200) name, @NotBlank description)`.
  - Salidas: `AdminProductDetailResponse` (campos del detalle público + `status`, `version`,
    `createdAt`, `updatedAt`, `firstPublishedAt`), `AdminProductSummaryResponse` (tarjeta
    pública + `status` + `version`, FR-019). Las clasificaciones devuelven los records públicos `NamedResponse` y
    `SeriesResponse`, que ya tienen exactamente los campos necesarios (las clasificaciones no
    tienen versión ni fechas).
  - **Mapper**: se amplía `CatalogMapper` con `toAdminDetail` y `toAdminSummary`. Las
    conversiones `Isbn → String`, `Money → long` y `toNamed` ya están ahí y se reutilizan.
  - Los DTO públicos no cambian.
- **Trade-off (VII)**:
  - *Grupo de validación `OnReplace`*: evita dos records casi idénticos de 14 campos (creación y
    reemplazo); cuesta una interfaz marcadora vacía exigida por Bean Validation (exenta como
    interfaz de framework) y `@Validated` en un método.
  - *Un mapper*: las conversiones son las mismas y cambian por la misma razón (la forma del
    producto); un `CatalogAdminMapper` duplicaría `toNamed`, `toString(Isbn)` y `toLong(Money)`.
  - *Reutilizar `NamedResponse`/`SeriesResponse`*: dos records admin idénticos no aportan nada
    hoy; si el admin necesita más campos, se crea entonces.
- **201 sin `Location`**: el navegador no puede leer la cabecera (CORS no la expone) y el cuerpo
  ya incluye `id` y `version`. Se responde `@ResponseStatus(CREATED)` con el detalle.

## R16. Transacciones

- `ProductAdminService` y `ClassificationAdminService`: `@Transactional` en la clase y
  `@Transactional(readOnly = true)` en los métodos de consulta (listado y detalle). El `flush`
  explícito de R4/R8 ocurre dentro de la transacción del método.

## R17. Estructura del código

- **Decision**: se sigue la organización por capas de `catalog` (`domain`, `application`, `web`,
  `config`) **sin** subpaquete `admin`. Servicios `ProductAdminService` y
  `ClassificationAdminService` en `application`; controladores `AdminProductController`,
  `AdminClassificationController` (autores, editoriales y géneros, como el
  `ClassificationController` público) y `AdminSeriesController` en `web`.
- **Rationale**: un subpaquete `catalog.admin` solo agruparía por actor; las entidades,
  repositorios y especificaciones son los mismos (VII: no dividir sin una razón de cambio
  distinta). Modulith trata todos los subpaquetes como internos igualmente.
- Sin fachada pública ni eventos hacia otros módulos (R11 de la 003 sigue vigente; Out of Scope).

## R18. Datos de prueba de la 003

- **`CatalogTestData`** (único archivo de soporte que cambia): el `INSERT` de productos añade
  `updated_at = created_at` y `first_published_at = created_at` salvo en `DRAFT` (`NULL`).
  `version` toma su `DEFAULT 0`. Los tests de la 003 que usan `UNPUBLISHED` siguen siendo válidos
  (tienen fecha de primera publicación) y siguen invisibles.
- Nombres repetidos en los datos de la 003 (`"Acción"`, `"Accion"`) aparecen en tests distintos,
  y cada test llama a `clear()` antes de insertar, así que los índices únicos nuevos no los
  rompen. **Verificar en implementación** con la suite completa.
- **`CatalogFixtures`** no cambia: la 003 lo dejó con reflexión a propósito (R10 de la 003) y no
  se rompe (los campos nuevos quedan `null` y los mapeos públicos no los leen). Los tests web
  nuevos crean entidades con las fábricas nuevas y un `Clock` fijo, y asignan la versión con
  `ReflectionTestUtils` (antes del `persist` es `null`).

## R19. Fuera de alcance confirmado

- Caché, auditoría por usuario, eventos de dominio, historial (VII, Out of Scope).
- Canonicalizar ISBN-10 → ISBN-13.
- Límite de tamaño de las listas `authorIds`/`genreIds` (la spec no lo pide).
