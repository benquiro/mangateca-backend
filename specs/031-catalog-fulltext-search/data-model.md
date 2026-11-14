# Data Model: Catalog Full-Text Search

**Feature**: `031-catalog-fulltext-search` | **Date**: 2026-11-14

Sin entidades, columnas ni atributos visibles nuevos. Cambian funciones e índices de base de datos y
aparecen dos tipos de consulta en `catalog.domain`.

## Migración `V20__catalog_fulltext_search.sql`

| Objeto | Definición | Uso |
|--------|------------|-----|
| Extensión | `CREATE EXTENSION IF NOT EXISTS fuzzystrmatch` | `levenshtein` (R4) |
| Función | `catalog_word_match(document text, word text) RETURNS boolean`, `LANGUAGE sql IMMUTABLE PARALLEL SAFE`, no `STRICT`: `to_tsvector('simple', catalog_normalize(document)) @@ plainto_tsquery('simple', catalog_normalize(word))` | Sinopsis por palabra completa (R1); nivel 4 sobre el título (R2) |
| Función | `catalog_title_resembles(title text, word text) RETURNS boolean`, `LANGUAGE sql IMMUTABLE PARALLEL SAFE`: alguna palabra de `catalog_normalize(title)` (separada por no alfanuméricos) con `abs(length - length(w)) <= 1`, longitud ≤ 255 y `levenshtein(t, catalog_normalize(w)) <= 1` | Tolerancia (R4) |
| Índice | `products_synopsis_fts_idx ON products USING GIN (to_tsvector('simple', catalog_normalize(synopsis)))` | Rama sinopsis (R1) |
| Índice | `series_name_trgm_idx ON series USING GIN (catalog_normalize(name) gin_trgm_ops)` | Rama serie (R1) |

Reglas: migración nueva, ninguna aplicada se modifica (IV). Solo crea objetos; reversible borrándolos.
Los índices se crean sin `CONCURRENTLY` (Flyway en transacción; tablas de catálogo pequeñas, igual que
V3/V4).

## Tipos de consulta (`com.mangateca.api.catalog.domain`)

### `SearchText` (record)

Texto de búsqueda ya interpretado, construido una vez desde `ProductSearchCriteria.text()`.

| Campo | Tipo | Regla |
|-------|------|-------|
| `text` | `String` | Texto sin espacios al inicio ni al final y con espacios internos colapsados; no vacío |
| `words` | `List<String>` | Palabras separadas por espacios; al menos una |
| `isbn` | `Optional<Isbn>` | Presente solo si el texto, sin guiones ni espacios, tiene forma de ISBN y es válido (lógica actual `isbnOf`) |

Invariantes en el constructor compacto: `text` no vacío, `words` no vacía. `SearchText.parse(@Nullable
String)` devuelve `Optional.empty()` para nulo o vacío (texto ignorado, FR-001).

### `ProductTextSearch` (clase final, métodos estáticos)

Agrupa las tres piezas que dependen del texto, para que compartan `SearchText` y las mismas ramas:

| Método | Devuelve | Requisito |
|--------|----------|-----------|
| `matches(SearchText)` | `Specification<Product>` | FR-001, FR-002, FR-008 (R1) |
| `orderedByRelevance(SearchText)` | `Specification<Product>` que fija `orderBy` fuera del conteo | FR-005, FR-006 (R2, R3) |
| `resembles(SearchText)` | `Specification<Product>` | FR-009 (R4) |
| `orderedBySimilarity(SearchText)` | `Specification<Product>` que fija `orderBy` fuera del conteo | FR-009 (R4) |

`ProductSpecifications.matchesText` delega en `ProductTextSearch.matches`; `matching(criteria)` no cambia
de firma, así que el listado de administración hereda FR-002 (FR-010).

## Relevancia (no persistida)

Entero 1..8 por fila, solo dentro de `ORDER BY` (spec: «no persistido ni expuesto»). Niveles en
[research.md §R2](research.md#r2-nivel-de-relevancia-fr-005). Desempate: `first_published_at DESC`,
`id ASC` (FR-006).

## Flujo de lectura pública

```text
ProductSearchRequest.toPageable()
  ├─ q vacío                       → sort pedido o createdAt,desc (relevance → createdAt,desc)
  └─ q presente
       ├─ sort ausente | relevance → Pageable sin orden  (= relevancia)
       └─ sort explícito           → Sort pedido + id
ProductQueryService.search(criteria, pageable)
  1. findPage(published ∧ matching ∧ [orderedByRelevance si sin orden], pageable)
  2. si total == 0 y hay texto:
       findPage(published ∧ filtros sin texto ∧ resembles ∧ [orderedBySimilarity si sin orden], pageable)
       (filtros sin texto = ProductSpecifications.from(criteria.withoutText()); withoutText() en el record
        ProductSearchCriteria devuelve una copia con text = null)
CatalogReads.searchProducts → caché por (criteria, page, size, sort) sin cambios
```
