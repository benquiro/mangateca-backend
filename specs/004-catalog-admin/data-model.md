# Data Model: Catalog Admin

**Feature**: `004-catalog-admin` | **Fecha**: 2026-11-07

Parte del modelo de la 003 ([data-model.md](../003-catalog-public-read/data-model.md)); aquí solo
se describe lo que cambia. Migración nueva `V4__catalog_admin.sql`; V1–V3 no se tocan. Hibernate
sigue con `ddl-auto=validate`, así que entidades y esquema deben coincidir (`SchemaDriftIT`).
Decisiones en [research.md](research.md).

## 1. Cambios en tablas

### `products`

| Columna | Antes (V3) | Después (V4) |
|---------|------------|--------------|
| `status` | `VARCHAR(12) NOT NULL`, `CHECK products_status_check (PUBLISHED, UNPUBLISHED)` | `VARCHAR(12) NOT NULL`, `CONSTRAINT products_status_ck CHECK (status IN ('DRAFT','PUBLISHED','UNPUBLISHED'))` |
| `version` | — | `BIGINT NOT NULL DEFAULT 0`. Control optimista (`@Version`) |
| `updated_at` | — | `TIMESTAMPTZ NOT NULL`. Relleno inicial: `created_at` |
| `first_published_at` | — | `TIMESTAMPTZ NULL`. Fecha de incorporación al catálogo («novedades», FR-015). Relleno inicial: `created_at` en las filas `PUBLISHED`; `NULL` en el resto |
| `created_at` | fecha de incorporación («novedades») | fecha de creación real. Solo la usa el orden del listado admin |

Restricción nueva: `CONSTRAINT products_first_published_ck CHECK ((status = 'DRAFT') =
(first_published_at IS NULL))`: un borrador nunca se publicó y cualquier otro estado sí.

Conversión de datos existentes (Clarifications): `PUBLISHED` sigue `PUBLISHED` con
`first_published_at = created_at` (el orden de «novedades» no cambia); `UNPUBLISHED` pasa a
`DRAFT` sin fecha de primera publicación.

Sin cambios: el resto de columnas, `NOT NULL` y `CHECK` de V3 (R15 de la 003: no se relaja ningún
`NOT NULL`), `products_isbn_uk`, `products_series_volume_uk`,
`products_series_volume_together_ck` y las FK.

### `genres`, `publishers`, `series`

Sin columnas nuevas. Índice único nuevo sobre el nombre normalizado (§3).

### `authors`, `product_authors`, `product_genres`

Sin cambios. Autores sin unicidad (FR-003).

## 2. Orden de `V4__catalog_admin.sql`

Probado el 2026-11-07 sobre `postgres:18` con V1–V3 y datos de ejemplo (research R2):

1. `ALTER TABLE products DROP CONSTRAINT products_status_check;`
2. `UPDATE products SET status = 'DRAFT' WHERE status = 'UNPUBLISHED';`
3. `ALTER TABLE products ADD CONSTRAINT products_status_ck CHECK (status IN ('DRAFT', 'PUBLISHED', 'UNPUBLISHED'));`
4. `ALTER TABLE products ADD COLUMN version BIGINT NOT NULL DEFAULT 0;`
5. `ALTER TABLE products ADD COLUMN updated_at TIMESTAMPTZ;` → `UPDATE … SET updated_at = created_at;` → `ALTER COLUMN updated_at SET NOT NULL;`
6. `ALTER TABLE products ADD COLUMN first_published_at TIMESTAMPTZ;` → `UPDATE … SET first_published_at = created_at WHERE status = 'PUBLISHED';` → `ADD CONSTRAINT products_first_published_ck …`
7. `DROP INDEX products_pub_created_idx;` → `CREATE INDEX products_pub_first_published_idx …`
8. Los tres `CREATE UNIQUE INDEX` de §3.

## 3. Índices

| Índice | Cambio | Definición | Uso |
|--------|--------|------------|-----|
| `products_pub_created_idx` | **eliminado** | `(created_at, id) WHERE status = 'PUBLISHED'` | ya no lo usa nadie |
| `products_pub_first_published_idx` | nuevo | `(first_published_at, id) WHERE status = 'PUBLISHED'` | «novedades» del catálogo público |
| `genres_name_normalized_uk` | nuevo | `UNIQUE (catalog_normalize(name))` | FR-003 y `existsByNormalizedName` |
| `publishers_name_normalized_uk` | nuevo | `UNIQUE (catalog_normalize(name))` | ídem |
| `series_name_normalized_uk` | nuevo | `UNIQUE (catalog_normalize(name))` | ídem |

No se añaden índices para el listado administrativo (R12 de la 003, Principio VII). Los parciales
de V3 sobre precio, fecha de publicación, título, tipo y editorial no cambian.

## 4. Restricciones que traduce la aplicación

Nombres confirmados en `information_schema` (research R2, R8). Cualquier otra violación es un
error de programación y responde 500.

| Restricción | Tabla | Traducción |
|-------------|-------|------------|
| `products_isbn_uk` | `products` | 409 `isbn-already-in-use` |
| `products_series_volume_uk` | `products` | 409 `volume-already-in-use` |
| `genres_name_normalized_uk`, `publishers_name_normalized_uk`, `series_name_normalized_uk` | clasificaciones | 409 `classification-name-already-in-use` |
| `products_publisher_id_fkey`, `products_series_id_fkey`, `product_authors_author_id_fkey`, `product_genres_genre_id_fkey` | `products`, intermedias | al escribir un producto: 400 de referencia inexistente; al eliminar una clasificación: 409 `classification-in-use` |

FKs y borrado: las FK hacia clasificaciones son `NO ACTION` (bloquean el borrado de una
clasificación referenciada, en cualquier estado del producto: FR-004) y las FK de
`product_authors`/`product_genres` hacia `products` son `ON DELETE CASCADE` (borrar un borrador
borra sus filas intermedias y no toca autores, géneros ni editorial: FR-020). V4 no las cambia.

## 5. Entidades JPA (`catalog.domain`)

### `Product` (cambios)

| Atributo nuevo | Tipo | Mapeo |
|----------------|------|-------|
| `version` | `@Nullable Long` | `@Version @Column(name = "version", nullable = false)`. `null` hasta el primer `persist` (research R4) |
| `updatedAt` | `Instant` | `@Column(name = "updated_at", nullable = false)` |
| `firstPublishedAt` | `@Nullable Instant` | `@Column(name = "first_published_at")` |

Constantes públicas compartidas con los DTO (research R6): `TITLE_MAX_LENGTH = 300`,
`LANGUAGE_MAX_LENGTH = 35`, `COVER_URL_MAX_LENGTH = 2048`, `COVER_URL_REGEX = "^https://\\S+$"` (URL `https` sin espacios; el contrato usa el mismo patrón).

| Método | Efecto | Reglas |
|--------|--------|--------|
| `static Product create(ProductData data, Clock clock)` | `id = UUID.randomUUID()`, `status = DRAFT`, `createdAt = updatedAt = clock.instant()`, `firstPublishedAt = null`, `version = null` | Todas las de FR-007 (vía `apply`) |
| `void replace(ProductData data, Clock clock)` | Reemplaza todos los datos y colecciones; `updatedAt = clock.instant()` | Todas las de FR-007 (vía `apply`); el estado, `createdAt` y `firstPublishedAt` no cambian |
| `void publish(Clock clock)` | `status = PUBLISHED`; `firstPublishedAt = now` solo si es `null`; `updatedAt = now` | `status.canTransitionTo(PUBLISHED)` o `IllegalStateException` |
| `void unpublish(Clock clock)` | `status = UNPUBLISHED`; `updatedAt = now` | `status.canTransitionTo(UNPUBLISHED)` o `IllegalStateException` |
| `boolean isDeletable()` | — | `status == DRAFT` |

Reglas que valida `apply(ProductData)` (`IllegalArgumentException` si alguna falla; FR-006,
FR-007):

- `type`, `publisher`, `publicationDate`, `price` no nulos.
- `title` no vacío y ≤ 300; `synopsis` no vacía; `language` no vacío y ≤ 35.
- `pageCount > 0`.
- `authors` y `genres` con al menos un elemento.
- `coverUrl` cumple `COVER_URL_REGEX` y ≤ 2048.
- `series` y `volumeNumber` ambos nulos o ambos presentes, con `volumeNumber > 0`.
- `price` (`Money`) e `isbn` (`Isbn`) ya son válidos por construcción.

Lo que **no** valida el dominio, porque necesita la base de datos (lo hace el servicio, §8):
unicidad de ISBN, volumen único por serie y existencia de las clasificaciones.

### `ProductData` (record nuevo, `catalog.domain`)

`ProductData(ProductType type, String title, String synopsis, Set<Author> authors, Publisher
publisher, Set<Genre> genres, @Nullable Isbn isbn, String language, int pageCount, LocalDate
publicationDate, Money price, String coverUrl, @Nullable Series series, @Nullable Integer
volumeNumber)`. Portador de datos para `create` y `replace`; sin lógica (research R6).

### Clasificaciones

| Entidad | Fábrica | Mutadores | Reglas |
|---------|---------|-----------|--------|
| `Author` | `create(String name)` | `rename(String name)` | nombre recortado, no vacío, ≤ 200 |
| `Publisher` | `create(String name)` | `rename(String name)` | nombre recortado, no vacío, ≤ 200 |
| `Genre` | `create(String name)` | `rename(String name)` | nombre recortado, no vacío, ≤ 100 |
| `Series` | `create(String name, String description)` | `rename(String name)`, `describe(String description)` | nombre recortado, no vacío, ≤ 200; descripción no vacía |

Las cuatro asignan `UUID.randomUUID()` en la fábrica y comparten el helper package-private
`ClassificationNames.require(String name, int maxLength)`. Cada entidad expone la constante
pública `NAME_MAX_LENGTH` (200 en `Author`, `Publisher` y `Series`; 100 en `Genre`), que reutilizan
los `@MaxStrippedLength` de los DTO de clasificaciones (misma fuente de límites que `Product`, research R6). Sin versión ni fechas
(Clarifications). La unicidad sin tildes ni mayúsculas la comprueba el servicio y la garantiza el
índice (§3).

## 6. Estados y transiciones (`PublicationStatus`)

```text
            publish                 unpublish
  DRAFT ─────────────▶ PUBLISHED ◀─────────────▶ UNPUBLISHED
                                     publish
```

| Desde \ Hacia | DRAFT | PUBLISHED | UNPUBLISHED |
|---------------|-------|-----------|-------------|
| DRAFT | ✗ | ✓ (fija `firstPublishedAt`) | ✗ |
| PUBLISHED | ✗ | ✗ | ✓ |
| UNPUBLISHED | ✗ | ✓ (`firstPublishedAt` no cambia) | ✗ |

`canTransitionTo(target)` implementa la tabla con `switch`. Cualquier ✗ → 409
`status-transition-not-allowed` sin cambiar estado ni versión.

Equivalencia con la spec: BORRADOR = `DRAFT`, PUBLICADO = `PUBLISHED`, DESPUBLICADO = `UNPUBLISHED`.

Visibilidad pública (sin cambios de la 003, §7): visible = `status = 'PUBLISHED'`. `DRAFT` y
`UNPUBLISHED` responden igual que un producto inexistente.

## 7. Consultas nuevas o modificadas

### `ProductRepository`

| Método | Uso | Notas |
|--------|-----|-------|
| `default Page<Product> findPage(Specification<Product>, Pageable)` | listado público y admin | Flujo de dos pasos de la 003 movido desde `ProductQueryService.search` (research R10): página de IDs + `count` + `findAllByIdIn` con grafo `authors`, `series`; reordena. 3 sentencias |
| `@EntityGraph({authors, genres, publisher, series}) Optional<Product> findWithDetailsById(UUID)` | detalle admin y escrituras | Sin filtro de estado. 1 sentencia |
| `boolean existsByIsbnAndIdNot(Isbn, UUID)` | FR-009 | Sirve para crear (id nuevo) y editar |
| `boolean existsBySeriesIdAndVolumeNumberAndIdNot(UUID, Integer, UUID)` | FR-009 | ídem |
| `boolean existsByAuthorsId(UUID)`, `existsByGenresId(UUID)`, `existsByPublisherId(UUID)`, `existsBySeriesId(UUID)` | FR-004 | Sin filtro de estado |

### `GenreRepository`, `PublisherRepository`, `SeriesRepository`

| Método | Uso |
|--------|-----|
| `@Query boolean existsByNormalizedName(String name, UUID excludedId)` | FR-003: `function('catalog_normalize', x.name) = function('catalog_normalize', :name) and x.id <> :excludedId` |
| `findById`, `findAll(Pageable)` (heredados) | detalle y listado admin; incluyen clasificaciones sin productos publicados |

`AuthorRepository` no cambia. `findVisible` / `findVisibleById` siguen siendo las del público.

### `ProductSpecifications`

| Método | Cambio |
|--------|--------|
| `matching(ProductSearchCriteria)` | nuevo: texto, tipo, género, autor, editorial, serie y precio, **sin** estado |
| `hasStatus(@Nullable PublicationStatus)` | nuevo: neutro si es `null` |
| `from(ProductSearchCriteria)` | mismo comportamiento: `published().and(matching(criteria))` |
| `published()`, `matchesText`, `hasType`, … | sin cambios |

## 8. Reglas que valida el servicio de aplicación

| Regla | Consulta | Respaldo ante carreras | Error |
|-------|----------|------------------------|-------|
| Producto existe | `findWithDetailsById` | — | 404 |
| Versión vigente (editar, cambiar estado, eliminar) | comparación `request.version` ≠ `product.version` | `@Version` → `ObjectOptimisticLockingFailureException` | 409 `stale-version` |
| Clasificaciones referenciadas existen | `findAllById` / `findById` | FK `*_fkey` | 400 con `errors` por campo |
| ISBN único | `existsByIsbnAndIdNot` | `products_isbn_uk` | 409 `isbn-already-in-use` |
| Volumen único en la serie | `existsBySeriesIdAndVolumeNumberAndIdNot` | `products_series_volume_uk` | 409 `volume-already-in-use` |
| Transición permitida | `status.canTransitionTo(target)` | — | 409 `status-transition-not-allowed` |
| Solo se elimina un borrador | `product.isDeletable()` | — | 409 `product-not-deletable` |
| Nombre único (géneros, editoriales, series) | `existsByNormalizedName` | `*_name_normalized_uk` | 409 `classification-name-already-in-use` |
| Clasificación sin uso al eliminar | `existsBy…Id` | FK `*_fkey` | 409 `classification-in-use` |
| Clasificación existe | `findById` | — | 404 |

Orden en las escrituras de producto: existe → versión → referencias → ISBN → volumen →
dominio (`replace` / `publish` / `unpublish`) → `saveAndFlush`/`flush` dentro de `try`.
En la creación no hay «existe» ni «versión», y el dominio va antes de ISBN y volumen:
`Product.create` genera el `id` que excluyen `existsByIsbnAndIdNot` y
`existsBySeriesIdAndVolumeNumberAndIdNot`. No cambia el resultado: Bean Validation ya garantiza
que `create` no falle por datos de entrada.

## 9. Comandos y criterios de aplicación

| Record | Paquete | Contenido |
|--------|---------|-----------|
| `ProductCommand` | `catalog.application` | Datos de entrada de producto con IDs (`Set<UUID> authorIds`, `UUID publisherId`, `Set<UUID> genreIds`, `@Nullable UUID seriesId`, …) e `Isbn`/`Money` ya construidos. El servicio resuelve los IDs a entidades y arma `ProductData` |
| `ProductSearchCriteria` | `catalog.domain` | Sin cambios; el listado admin pasa el estado aparte |
