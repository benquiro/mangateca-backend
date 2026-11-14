---
description: "Task list for 031-catalog-fulltext-search"
---

# Tasks: Catalog Full-Text Search

**Input**: Design documents from `/specs/031-catalog-fulltext-search/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/catalog-search.yaml](contracts/catalog-search.yaml),
[quickstart.md](quickstart.md)

**Constitución**: v8.0.0 (sin enmiendas)

## Reglas de esta lista

- **Tests (Principio VI)**: solo los que fija el plan (sin unitario de `SearchText`: no es una invariante de dinero,
  stock, totales ni estados; su `parse` se cubre por T004 y T005):
  - IT con PostgreSQL (Testcontainers) para la coincidencia (`ProductSearchIT`), el orden, la paginación y la
    tolerancia (`ProductQueryServiceIT`) y la administración (`ProductAdminIT`); slice web (`ProductControllerTests`)
    para `sort`; semilla (`SeedDataIT`).
  - Sin tests de DTO, mappers ni getters. Sin objetivo de cobertura.
- `ModularityTests`, `ApiApplicationTests`, `SchemaDriftIT`, `OpenApiContractIT`, `PublicContractTests`,
  `ApiExamplesSeedIT` y `WalkthroughsIT` **ya existen** y MUST seguir en verde en cada checkpoint. Sin dependencias
  nuevas entre módulos ni dependencias Maven.
- **SC-002**: los tests de coincidencia existentes de 003 en `ProductSearchIT` no cambian sus expectativas; solo se
  añaden casos.
- **Test-first**: dentro de cada fase, las tareas `[TEST]` van antes que la implementación que cubren y deben fallar
  (o no compilar) hasta que exista.
- **Fixtures**: `tcatalog/support/CatalogFixtures.java` y `CatalogTestData.java` (existentes); conteo de consultas con
  `tcatalog/support/QueryCounter.java`.
- **Texto literal (FR-008)**: todo valor del usuario va como parámetro enlazado; `LIKE` con el escape actual
  (`escapeLike`, carácter `\`); sinopsis y título por palabra con `plainto_tsquery` dentro de `catalog_word_match`.
  Nunca concatenar el texto en SQL ni usar `JpaSort.unsafe`.

## Format: `- [ ] [ID] [P?] [USn?] [Tipo] Descripción — ruta(s) — requisito / escenario`

- **[P]**: no comparte archivos con otra `[P]` de la misma fase y puede ir en paralelo con ellas una vez cumplidas sus
  dependencias. **Nunca** en tareas que tocan `ProductTextSearch`, `ProductSpecifications` ni `ProductQueryService`
  (compartidos entre historias).
- **[USn]**: historia de `spec.md` (US1 relevancia, US2 sinopsis y serie, US3 tolerancia a errores).
- **Tipo**: `[TEST]`, `[CODE]`, `[MIGRATION]`, `[SEED]` o `[DOC]`.
- «**Modifica (NNN)**» marca un archivo existente de la feature NNN.
- Abreviaturas de ruta: `catalog/` = `src/main/java/com/mangateca/api/catalog/`; `tcatalog/` =
  `src/test/java/com/mangateca/api/catalog/`; `tseed/` = `src/test/java/com/mangateca/api/platform/seed/`;
  `res/` = `src/main/resources/`.

---

## Phase 1: Setup (migración V20)

**Purpose**: objetos de base de datos que usan la coincidencia ampliada y la tolerancia.

- [X] T001 [MIGRATION] `V20__catalog_fulltext_search.sql`, solo creación de objetos (ninguna migración aplicada se
  modifica; índices sin `CONCURRENTLY`):
  `CREATE EXTENSION IF NOT EXISTS fuzzystrmatch`;
  función `catalog_word_match(document text, word text) RETURNS boolean`, `LANGUAGE sql IMMUTABLE PARALLEL SAFE`,
  **no** `STRICT`, cuerpo `to_tsvector('simple', catalog_normalize(document)) @@ plainto_tsquery('simple',
  catalog_normalize(word))`;
  función `catalog_title_resembles(title text, word text) RETURNS boolean`, `LANGUAGE sql IMMUTABLE PARALLEL SAFE`:
  verdadero si alguna palabra de `catalog_normalize(title)` (separada por no alfanuméricos) cumple, dentro de un
  `CASE` que fija el orden de evaluación, `abs(length(t) - length(w)) <= 1`, `length(t) <= 255` y
  `levenshtein(t, catalog_normalize(w)) <= 1`;
  índice `products_synopsis_fts_idx ON products USING GIN (to_tsvector('simple', catalog_normalize(synopsis)))`;
  índice `series_name_trgm_idx ON series USING GIN (catalog_normalize(name) gin_trgm_ops)` —
  `res/db/migration/V20__catalog_fulltext_search.sql` — data-model «Migración», R1, R4

**Checkpoint**: `SchemaDriftIT` y `ProductSearchIT` en verde con V20 aplicada.

---

## Phase 2: Foundational (texto interpretado y coincidencia extraída)

**Purpose**: `SearchText` y `ProductTextSearch` reproducen exactamente la coincidencia de 003; las historias amplían
desde aquí. Bloquea US1–US3.

- [X] T002 [CODE] Record `SearchText(String text, List<String> words, Optional<Isbn> isbn)` con
  `static Optional<SearchText> parse(@Nullable String)`: recorta, colapsa espacios internos y separa palabras; mueve
  desde `ProductSpecifications` `ISBN_SHAPE`, `WHITESPACE` y la lógica de `isbnOf`; invariantes en el constructor
  compacto («`text` no vacío», «`words` no vacía») — `catalog/domain/SearchText.java`,
  **Modifica (003)** `catalog/domain/ProductSpecifications.java` — data-model «SearchText»
- [X] T003 [CODE] Clase final `ProductTextSearch` (constructor privado, métodos estáticos) con
  `matches(SearchText)`: mueve desde `ProductSpecifications` `wordMatches`, `normalized`, `escapeLike` y la rama ISBN
  sin cambiar el SQL resultante (`id IN (títulos UNION autores)` por palabra, o ISBN igual).
  `ProductSpecifications.matchesText(@Nullable String)` delega: `SearchText.parse(text).map(ProductTextSearch::matches)`
  o especificación vacía; `matching(criteria)` y `from(criteria)` no cambian de firma —
  `catalog/domain/ProductTextSearch.java`, **Modifica (003)** `catalog/domain/ProductSpecifications.java` —
  data-model «ProductTextSearch», FR-001, R6

**Checkpoint**: `ProductSearchIT`, `ProductQueryServiceIT` y `ProductAdminIT` en verde sin cambios
(SC-002 como línea base).

---

## Phase 3: User Story 1 - Resultados más relevantes primero (Priority: P1) 🎯 MVP

**Goal**: con `q` y sin `sort`, el listado público ordena por la jerarquía de FR-005 con desempate estable.

**Independent Test**: catálogo con «Monster», «Monster Hunter Stories» y un autor «Monsterini»; `q=monster` sin `sort`
devuelve ese orden; páginas sucesivas sin repetidos ni huecos.

- [X] T004 [US1] [TEST] **Modifica (003)** `ProductQueryServiceIT`, casos de relevancia vía `ProductQueryService.search`
  con `Pageable` sin orden: US1-1 (`monster` → «Monster», «Monster Hunter Stories», producto del autor «Monsterini»;
  añade un título con «monster» como palabra completa no inicial, nivel 4, y «Little Monsters», nivel 5, en su
  posición); US1-2 (ISBN con y sin guiones → ese producto primero); US1-3 (`size=2`, páginas 0..n concatenadas = la
  lista sin paginar, sin repetidos ni huecos; empates por `first_published_at DESC`, luego `id ASC`, FR-006); US1-4
  (filtros tipo, género, autor, editorial, serie y precio combinados con `q`: solo los que cumplen todo, en orden de
  relevancia); texto con espacios repetidos (`"  monster   hunter "`) clasifica igual que `monster hunter`; FR-008 con
  orden por relevancia: `q` con `%`, `_`, `\`, `"`, `'`, `&`, `|`, `!`, `:` y `100%_` (palabra de prefijo con
  comodines) → sin error y como literal (un título «100%_Real» queda en nivel 3 y «1000 Real» no coincide); FR-005
  ejemplo `monster urasawa` (`monster` en el título, `urasawa` en el autor) queda en nivel 6 detrás
  de un título con ambas palabras; producto que coincide por título y autor aparece una vez; `totalElements` correcto
  con el orden aplicado (el conteo no lleva `ORDER BY`); orden explícito (`price,desc`) respetado; sin N+1
  (`QueryCounter`, mismo número de consultas que una búsqueda sin orden); FR-011: tras editar el título por
  `ProductAdminService`, la siguiente lectura por `CatalogReads.searchProducts` refleja el nivel nuevo —
  `tcatalog/application/ProductQueryServiceIT.java` — US1-1…4, FR-004…FR-006, FR-011, SC-001
- [X] T005 [P] [US1] [TEST] **Modifica (003)** `ProductControllerTests` (`@WebMvcTest`, servicio simulado, capturar el
  `Pageable`): `sort=relevance` y `sort=relevance,desc` con `q` → `Pageable` sin orden; sin `sort` con `q` → sin orden;
  `q` en blanco o ausente sin `sort` → `createdAt,desc` + `id`; `sort=relevance` sin `q` → `createdAt,desc` + `id`
  (FR-007); `q` con `sort=title,asc` → `title,asc` + `id`; `sort=relevance,asc` y `sort=foo` → 400 `ProblemDetail` con
  `detail` exacto «sort debe ser relevance, title, price, publicationDate o createdAt, opcionalmente seguido de ,asc o
  ,desc (relevance solo admite ,desc)» — `tcatalog/web/ProductControllerTests.java` — FR-003, FR-004, FR-007
- [X] T006 [US1] [CODE] **Modifica (003)** `ProductSearchRequest`: `@Pattern(regexp =
  "^((title|price|publicationDate|createdAt)(,(asc|desc))?|relevance(,desc)?)$", message = "sort debe ser relevance,
  title, price, publicationDate o createdAt, opcionalmente seguido de ,asc o ,desc (relevance solo admite ,desc)")`;
  el constructor deja `sort` tal cual (sin `DEFAULT_SORT`); `toPageable()`: texto presente (mismo criterio que
  `toCriteria()`) y `sort` ausente, `relevance` o `relevance,desc` → `PageRequest.of(page, size)` sin orden; sin
  texto y `sort` ausente o `relevance[,desc]` → `createdAt,desc` + `id`; en otro caso, el orden pedido + `id` como hoy
  — `catalog/web/ProductSearchRequest.java` — FR-003, FR-004, FR-007, R3, R5
- [X] T007 [US1] [CODE] `ProductTextSearch.orderedByRelevance(SearchText)`: `Specification` que, solo si
  `query.getResultType()` no es `Long`/`long`, fija `orderBy(asc(nivel), desc(firstPublishedAt), asc(id))` y devuelve
  predicado nulo. Nivel = `CASE` de R2: 1 si `isbn` presente y `product.isbn = :isbn`; 2 si
  `catalog_normalize(title) = catalog_normalize(:text)`; 3 si `catalog_normalize(title) LIKE
  catalog_normalize(:prefix) ESCAPE '\'`, con `:prefix = escapeLike(text) + "%"` armado en Java (se escapa **antes** de
  normalizar en BD, igual que el patrón actual de `wordMatches`; reutilizar `escapeLike` y `normalized` movidos en
  T003); 4 si `catalog_word_match(title, w)` para todas las palabras;
  si no, `GREATEST` por palabra de (5 título `LIKE %w%`, 6 `EXISTS` autor `LIKE %w%`, 7 `EXISTS` serie `LIKE %w%`,
  8 en otro caso) — la normalización del texto ocurre en BD con `catalog_normalize`, no en Java —
  **Modifica** `catalog/domain/ProductTextSearch.java` — FR-005, FR-006, R2, R3
- [X] T008 [US1] [CODE] **Modifica (003)** `ProductQueryService.search`: si `criteria.text()` produce un `SearchText`
  y `publicSort(pageable)` no tiene orden, combinar `ProductSpecifications.from(criteria)` con
  `ProductTextSearch.orderedByRelevance(searchText)`; `publicSort` conserva `Sort.unsorted()`; `volumes()` y la caché
  de `CatalogReads` sin cambios — `catalog/application/ProductQueryService.java` — FR-004, R3

**Checkpoint**: T004 y T005 en verde; `CatalogCacheTests` en verde.

---

## Phase 4: User Story 2 - Encontrar productos por su contenido (Priority: P2)

**Goal**: cada palabra coincide también en el nombre de la serie (fragmento) y en la sinopsis (palabra completa), por
debajo de las coincidencias de título.

**Independent Test**: un producto cuya palabra distintiva solo está en su sinopsis aparece al buscarla, detrás de los
que la tienen en el título.

- [X] T009 [US2] [TEST] **Modifica (003)** `ProductSearchIT`, casos nuevos: US2-1 (`piratas` solo en la sinopsis →
  aparece); US2-2 (sinopsis con «mañana» y ningún campo con `ana` → no aparece); US2-3 (volumen de la serie «Dragon
  Ball» sin el nombre en el título, `dragon ball` → aparece); palabras en campos distintos (una en la sinopsis, otra en
  el título) → coincide; palabras comunes `de`, `la`, `a` → los resultados de 003 se mantienen; `X-Men` en sinopsis con
  `x-men`; caracteres `%`, `_`, `\`, `"`, `'`, `&`, `|`, `!`, `:` → sin error y como literal; texto de 100 caracteres →
  responde; productos no publicados nunca en `from(criteria)` — `tcatalog/domain/ProductSearchIT.java` — US2-1…3,
  FR-002, FR-008, SC-005, edge cases
- [X] T010 [US2] [TEST] **Modifica** `ProductQueryServiceIT`: US2-4 (título antes que serie o sinopsis); escalera
  completa `monster` niveles 2→8 (añade un volumen de una serie con «Monster» en el nombre y no en el título, nivel 7, y
  un producto con la palabra «monster» solo en la sinopsis, nivel 8) — `tcatalog/application/ProductQueryServiceIT.java`
  — US2-4, FR-005
- [X] T011 [P] [US2] [TEST] **Modifica (004)** `ProductAdminIT`: `GET /api/v1/admin/products?q=piratas` encuentra por
  sinopsis y `q=<palabra de la serie>` por serie, incluidos productos no publicados; el orden por defecto sigue siendo
  `createdAt,desc` — `tcatalog/application/ProductAdminIT.java` — FR-010, quickstart #15
- [X] T012 [US2] [CODE] `ProductTextSearch.matches`: dos ramas nuevas en el `UNION` por palabra — serie:
  `product.series` con `catalog_normalize(series.name) LIKE '%w%'` (escape); sinopsis:
  `cb.isTrue(cb.function("catalog_word_match", Boolean.class, root.get("synopsis"), <w como parámetro enlazado>))`
  — la rama ISBN no cambia — **Modifica** `catalog/domain/ProductTextSearch.java` — FR-002, FR-008, R1

**Checkpoint**: T009–T011 en verde; las expectativas de 003 en `ProductSearchIT` intactas (SC-002).

---

## Phase 5: User Story 3 - Tolerancia a errores de escritura (Priority: P3)

**Goal**: si la búsqueda normal no devuelve nada, el listado público devuelve títulos parecidos (una letra de
diferencia en palabras de 4+ letras) que cumplen los filtros.

**Independent Test**: `berserc` sin otras coincidencias devuelve «Berserk»; `bers` con coincidencias normales no añade
parecidos.

- [X] T013 [US3] [TEST] **Modifica** `ProductQueryServiceIT`: US3-1 (`berserc` → «Berserk»; también `bersek`
  omitida, `berserkk` añadida, `rune` → «Dune» primera letra); US3-2 (`bers` con otra coincidencia normal → solo las
  normales); US3-3 (`zzqxw` → página vacía, `totalElements` 0, sin error); palabras de menos de 4 letras solo por
  fragmento; parecidos que no cumplen un filtro (tipo) o no publicados no aparecen; orden por similitud y desempate
  FR-006; orden explícito (`price,asc`) respetado en parecidos; título con una palabra de 300 caracteres sin error;
  FR-008 en la tolerancia: `q=%%%%` y `q=a&b!|c:` (palabras de 4+ caracteres que llegan a `catalog_title_resembles`) →
  sin error, solo títulos que se parecen al texto literal;
  transposición (`pokemno`) no coincide — `tcatalog/application/ProductQueryServiceIT.java` — US3-1…3, FR-009, SC-006
- [X] T014 [P] [US3] [TEST] **Modifica (004)** `ProductAdminIT`: `q=berserc` en administración → vacío (sin
  tolerancia) — `tcatalog/application/ProductAdminIT.java` — FR-010
- [X] T015 [US3] [CODE] `ProductTextSearch.resembles(SearchText)`: cada palabra coincide con el título — menos de 4
  letras por fragmento (`LIKE` con escape); 4 o más por fragmento **o** `catalog_title_resembles(title, w)` — y
  `orderedBySimilarity(SearchText)`: solo fuera del conteo, `orderBy(desc(similarity(catalog_normalize(title),
  catalog_normalize(:text))), desc(firstPublishedAt), asc(id))` — **Modifica** `catalog/domain/ProductTextSearch.java`
  — FR-009, R4
- [X] T016 [US3] [CODE] **Modifica (003)** `ProductQueryService.search`: si hay `SearchText` y la primera página da
  `totalElements == 0`, segunda consulta con `published ∧ filtros sin texto ∧ resembles` (+ `orderedBySimilarity` si
  el `Pageable` no tiene orden); los filtros sin texto vía `ProductSpecifications.from` sobre una copia del criterio con
  `text = null` (método `withoutText()` en `ProductSearchCriteria`). Sin texto o con resultados, sin segunda consulta;
  administración no la usa — `catalog/application/ProductQueryService.java`,
  `catalog/domain/ProductSearchCriteria.java` — FR-009, FR-010, R4

**Checkpoint**: T013 y T014 en verde; T004, T009–T011 siguen en verde.

---

## Phase 6: Datos semilla (feature 011)

**Purpose**: la semilla muestra cada nivel de FR-005 y un caso de FR-009 (FR-013).

- [X] T017 [SEED] `V12__catalog_search.sql`, con IDs fijos siguiendo la convención de `docs/seed-data.md`.
  Filas de clasificación nuevas: autor «Monsterini», serie «Monster Rancher» (visible) y, si no existe, serie
  «Dragon Ball»; cada producto nuevo con editorial, al menos un autor y un género existentes (relaciones en
  `product_authors`/`product_genres`). Productos **publicados**, con su reposición inicial de stock y títulos fijos:
  «Monster» (nivel 2); «Monster Hunter Stories» (3); «El pequeño Monster» (4, palabra completa no inicial); «Little
  Monsters» (5, solo fragmento); «La casa del lago» con autor «Monsterini» (6); volumen 1 de la serie «Monster Rancher»
  titulado «Granja de leyendas» (7, «monster» solo en la serie); «Noches de feria» con la
  palabra «monster» solo en la sinopsis (8). Ninguno de esos títulos, autores, series ni sinopsis contiene «monster»
  fuera del campo de su nivel. Además: «Mar abierto» con «piratas» solo en la sinopsis; volumen de «Dragon Ball»
  titulado «La saga de Freezer» (sin el nombre de la serie); un producto con «mañana» en la sinopsis y ningún campo con
  `ana`; «Berserk, Vol. 1» ya existe (comprobar que `berserc` no coincide normalmente). El nivel 1 usa el ISBN de un
  producto existente. Termina con `SELECT seed.assert_invariants();` —
  `res/db/seed/V12__catalog_search.sql` — FR-013, R7, plan «Escenarios semilla»
- [X] T018 [TEST] **Modifica (011)** `SeedDataIT`: con la semilla completa y `GET /api/v1/products`, `q=monster` sin
  `sort` devuelve los 7 productos de T017 en orden 2→8; ISBN con y sin guiones primero; `piratas`, `dragon ball`,
  `ana`, `berserc` («Berserk, Vol. 1» entre los 3 primeros); al menos 20 búsquedas de referencia (títulos exactos,
  inicios de título, autores, ISBN) con el esperado primero en título exacto/ISBN y entre los 3 primeros en el resto;
  recuento de productos actualizado — `tseed/SeedDataIT.java` — FR-013, SC-001, SC-006
- [X] T019 [P] [DOC] **Modifica (011)** `docs/seed-data.md`: §Catálogo › Búsqueda con cada consulta de ejemplo y su
  orden esperado, IDs de los productos nuevos y recuento de productos — `docs/seed-data.md` — FR-013

**Checkpoint**: T018 en verde; `ApiExamplesSeedIT` y `WalkthroughsIT` en verde (ajustar ejemplos en `res/openapi/` si
el recuento o el orden por defecto con `q` los cambia).

---

## Phase 7: Polish & Cross-Cutting (contrato, documentación, carga, validación)

- [X] T020 [DOC] **Modifica (003)** anotaciones OpenAPI de `listProducts` (descripciones de `q` y `sort`, ejemplos
  `relevance` y `price,desc`, ejemplo 400 `invalidSort`) según [contracts/catalog-search.yaml](contracts/catalog-search.yaml);
  sección de búsqueda en `res/openapi/guide.md` (clave `relevance`, orden por defecto con y sin `q`, tolerancia de
  FR-009, mensaje de `sort`); descripción de `q` del listado de administración (`GET /api/v1/admin/products`: título,
  autores, nombre de la serie y sinopsis, sin tolerancia, orden por defecto sin cambios) en su controlador; regenerar con `./mvnw test -Dtest=OpenApiContractIT -Dmangateca.openapi.update=true` y
  `docs/api/`. No editar `docs/api/published/1.0.0/` — `catalog/web/ProductController.java`,
  `catalog/web/AdminProductController.java`, `catalog/web/ProductSearchRequest.java`, `res/openapi/`, `docs/api/` — FR-012
- [X] T021 [DOC] **Modifica (028)** `docs/api/acknowledgements/1.1.0.md`: una línea por cada incompatible que
  `PublicContractTests`/`Changelog.evaluate` detecten de la 031 (p. ej. el patrón de `sort`), y ninguna más; el cambio
  de orden por defecto con `q` se documenta en la descripción de `sort` y en `res/openapi/guide.md` —
  `docs/api/acknowledgements/1.1.0.md` — FR-012, R5
- [X] T022 [P] [CODE] **Modifica** `CatalogAndPurchaseSimulation`: añadir a la mezcla de términos de búsqueda una
  palabra común (`de`) y un término que active la tolerancia (`berserc`) —
  `src/test/java/com/mangateca/api/loadtest/CatalogAndPurchaseSimulation.java` — R8, SC-004
- [X] T023 [DOC] Medir SC-003 (peticiones secuenciales sin caché con `q` por relevancia, incluidas `de` y un término de
  tolerancia, 10 000 productos de `load-test/`, p95 < 500 ms) y SC-004 (`load-test/run.sh`, p95 lectura < 300 ms con 100
  visitantes); comprobar índices con quickstart §4; registrar en `docs/performance.md`. Si SC-003 falla, `EXPLAIN
  ANALYZE` antes de cambiar el diseño — `docs/performance.md` — SC-003, SC-004, R8
- [X] T024 Validación final: `./mvnw verify` sin advertencias; quickstart §3 escenarios 1–15 en local con perfil `dev` —
  `specs/031-catalog-fulltext-search/quickstart.md` — SC-001…SC-006

---

## Dependencies & Execution Order

- **Phase 1**: T001 sin dependencias.
- **Phase 2** depende de T001 (los IT cargan V20). T002 → T003.
- **US1 (Phase 3)** depende de Phase 2. T004/T005 (RED) → T006 → T007 → T008.
- **US2 (Phase 4)** depende de Phase 2 y de T007 (los niveles 7–8 ya existen en el `CASE`; T010 los ejercita).
  T009/T010/T011 (RED) → T012.
- **US3 (Phase 5)** depende de T008 (flujo de `search`) y de T012 (la búsqueda normal ya es la ampliada antes de decidir
  el respaldo). T013/T014 (RED) → T015 → T016.
- **Semilla (Phase 6)** depende de US1–US3.
- **Phase 7**: T020 tras T006; T021 tras T020; T022 en cualquier momento; T023 tras T017; T024 al final.

```text
Setup ─▶ Foundational ─▶ US1 ─▶ US2 ─▶ US3 ─▶ Semilla ─▶ Polish
```

Las historias comparten `ProductTextSearch` y `ProductQueryService`, así que se implementan en secuencia; cada una se
prueba de forma independiente con sus fixtures.

## Parallel Opportunities

- US1: T005 (slice web) en paralelo con T004.
- US2: T011 (`ProductAdminIT`) en paralelo con T009/T010.
- US3: T014 en paralelo con T013.
- Phase 6–7: T019 y T022 en paralelo con cualquiera.

```text
# US1, tests RED en paralelo
T004 ProductQueryServiceIT | T005 ProductControllerTests
# US2, tests RED en paralelo
T009 ProductSearchIT | T011 ProductAdminIT   (T010 tras T004, mismo archivo)
```

## Implementation Strategy

- **MVP**: Phase 1 + Phase 2 + US1 (orden por relevancia sobre título, autores e ISBN). Ya entrega el valor central.
- Después US2 (sinopsis y serie), US3 (tolerancia), semilla y Phase 7.
- **Commits sugeridos** (agrupados por fase, Conventional Commits con IDs de tarea):
  1. `feat(catalog): rank catalog search results by relevance (T001-T008)`.
  2. `feat(catalog): search synopsis and series names and tolerate typos (T009-T016)`.
  3. `chore(seed): catalog search seed scenarios, api docs, and performance (T017-T024)`.

## Trazabilidad escenarios → tests

| Escenarios | Test |
|-----------|------|
| FR-001 (texto ignorado, espacios, ISBN con y sin guiones) | T004 `ProductQueryServiceIT`, T005 `ProductControllerTests` |
| SC-002 (sin pérdidas respecto de 003) | `ProductSearchIT` existente (checkpoints Phase 2 y 4) |
| US1-1…4, FR-004…FR-006, FR-011, SC-001 | T004 `ProductQueryServiceIT` |
| FR-003, FR-004, FR-007, edge «orden explícito» | T005 `ProductControllerTests` |
| US2-1…3, FR-002, FR-008, SC-005, edge «palabras comunes», «caracteres especiales», «100 caracteres», «no publicado» | T009 `ProductSearchIT` |
| US2-4, FR-005 (niveles 7–8) | T010 `ProductQueryServiceIT` |
| FR-010 | T011, T014 `ProductAdminIT` |
| US3-1…3, FR-009, SC-006, edge «parecidos con filtros» | T013 `ProductQueryServiceIT` |
| FR-013, SC-001, SC-006 (semilla) | T018 `SeedDataIT` |
| FR-012 | T020, `OpenApiContractIT`, `PublicContractTests` |
| SC-003, SC-004 | T023 (medición manual registrada) |
