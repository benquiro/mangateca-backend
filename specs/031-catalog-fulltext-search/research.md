# Research: Catalog Full-Text Search

**Feature**: `031-catalog-fulltext-search` | **Date**: 2026-11-14 | **Spec**: [spec.md](spec.md)

Punto de partida (003/025): `ProductSpecifications.matchesText` exige que cada palabra aparezca
(`LIKE '%w%'` sobre `catalog_normalize`) en el título o en algún autor, con una subconsulta
`id IN (títulos UNION autores)` por palabra, o que el texto sea el ISBN. Índices GIN de trigramas sobre
`catalog_normalize(products.title)` y `catalog_normalize(authors.name)` (V3). El orden lo da el
`Pageable` (lista blanca en `ProductSearchRequest`) y `ProductRepository.findPage` pagina IDs y después
carga entidades. `CatalogReads` cachea la página con clave `(criteria, page, size, sort)`.

## R1. Coincidencia ampliada (FR-001, FR-002, FR-008)

**Decision**: cada palabra sigue resolviéndose como `id IN (UNION de ramas)`, con dos ramas nuevas:

- **Serie** (fragmento): productos cuya serie cumple `catalog_normalize(series.name) LIKE '%w%'`.
  Índice nuevo GIN de trigramas sobre `catalog_normalize(series.name)`.
- **Sinopsis** (palabra completa): `catalog_word_match(products.synopsis, w)`, una función SQL nueva
  que se expande a
  `to_tsvector('simple', catalog_normalize(doc)) @@ plainto_tsquery('simple', catalog_normalize(w))`.
  Índice nuevo GIN sobre `to_tsvector('simple', catalog_normalize(synopsis))`.

La función es `LANGUAGE sql IMMUTABLE PARALLEL SAFE` y **no** `STRICT`, para que el planificador la
inline y la expresión coincida con el índice (igual que hoy ocurre con `catalog_normalize`). La rama de
ISBN no cambia. Al sumar ramas con `OR` por palabra, todo resultado de 003 sigue apareciendo (FR-001).

**Verificado** (2026-11-14, PostgreSQL 18 del entorno local, transacción revertida):
`EXPLAIN SELECT id FROM products WHERE catalog_word_match(synopsis, 'piratas')` produce
`Bitmap Index Scan` sobre el índice de expresión, con la función ya inlineada en la condición.
Resultados: `('La mañana de los piratas','PIRATAS')` → verdadero; `('mañana','ana')` → falso;
`('de la mar','de')` → verdadero; `('texto','%')` → falso con un `NOTICE` (no error);
`('texto','a & b | !c :*')` → falso sin error; `('X-Men','x-men')` → verdadero. Sobre la semilla actual,
`ana` no coincide por sinopsis con ningún producto.

**Rationale**:
- Configuración `simple`: sin lista de palabras vacías ni stemming, así `de`, `la` o `a` siguen
  coincidiendo (caso borde) y `ana` no coincide con «mañana» (token `manana`).
- `plainto_tsquery` trata el texto como literal: no interpreta `&`, `|`, `!`, `:` ni comillas, y una
  palabra sin lexemas (`%`) produce una consulta vacía que no coincide sin error (FR-008). Esa palabra
  aún puede coincidir por la rama de título (`LIKE` con escape, sin cambios).
- Rama por índice en vez de `OR` con `EXISTS` correlacionado: misma razón que 003 (cada rama usa su
  índice; un `OR` correlacionado recorre la tabla).

**Alternatives considered**:
- `LIKE '%w%'` también en la sinopsis: rechazado por FR-002 (palabra completa) y por ruido.
- Expresión regular `\mw\M`: exige escapar metacaracteres y no usa índice.
- `@@` directo vía `FunctionContributor` de Hibernate: funciona, pero añade una clase de registro de
  funciones; la función SQL inlineada consigue lo mismo con el mecanismo ya usado (verificado arriba).
- Columna `tsvector` generada y persistida: más almacenamiento y migración de datos sin ganancia sobre
  el índice de expresión.

## R2. Nivel de relevancia (FR-005)

**Decision**: la relevancia es un entero 1..8 (menor = mejor) calculado en SQL con `CASE`:

```text
CASE
  WHEN isbn = :isbn                                        THEN 1   -- solo si el texto tiene forma de ISBN válido
  WHEN catalog_normalize(title) = :normalizedText          THEN 2
  WHEN catalog_normalize(title) LIKE :normalizedText || '%' THEN 3   -- con escape LIKE
  WHEN catalog_word_match(title, w1) AND ... AND (wn)      THEN 4
  ELSE GREATEST(level(w1), ..., level(wn))                         -- 5..8
END
level(w) = CASE WHEN title LIKE %w%  THEN 5
                WHEN EXISTS autor LIKE %w% THEN 6
                WHEN EXISTS serie LIKE %w% THEN 7
                ELSE 8 END                                          -- ya filtrado: si no, sinopsis
```

- `:normalizedText` es el texto con espacios colapsados y pasado por `catalog_normalize` en BD (no se
  replica la normalización en Java).
- Igualdad de título (nivel 2): `catalog_normalize(title)` contra el texto normalizado, sin quitar
  puntuación: buscar `berserk vol 1` no es igual a «Berserk, Vol. 1» (cae en 4). Es la lectura literal
  de «título normalizado igual al texto normalizado».
- Cada palabra toma su mejor nivel 5..8 y el producto el peor (`GREATEST`), tal como fija la
  clarificación. El `ELSE 8` es seguro porque la fila ya cumplió el filtro de R1.

**Rationale**: la jerarquía es discreta y explícita; `ts_rank` u otra puntuación continua no la
reproduce y no permite probar el orden de forma determinista.

**Alternatives considered**: `ts_rank_cd` con pesos por campo (A título, B autor, ...) — no distingue
igualdad exacta ni prefijo y su valor depende de la frecuencia; ordenar en Java — obliga a cargar todos
los resultados para paginar.

## R3. Ordenar y paginar por relevancia (FR-004, FR-006, FR-007)

**Decision**: `ProductSearchRequest.toPageable()` devuelve un `Pageable` **sin orden** cuando el orden
efectivo es relevancia (hay texto y `sort` ausente, `relevance` o `relevance,desc`). Sin texto, la
relevancia se traduce a `createdAt,desc` (FR-007). `ProductQueryService.search` detecta
«texto presente + pageable sin orden» y añade la especificación de orden, que fija
`ORDER BY relevancia ASC, first_published_at DESC, id ASC` en la consulta de IDs.

La especificación solo pone `orderBy` cuando la consulta no es de conteo (`Long`).

**Verificado** en las fuentes de `spring-data-jpa` 4.1.2 (versión del proyecto):
- `FetchableFluentQueryBySpecification.readPage` usa `pageable.getSortOr(this.sort)`; con ambos sin
  orden llega `Sort.unsorted()`.
- `SimpleJpaRepository.getQuery(ReturnedType, …)` aplica la especificación y solo después
  `if (sort.isSorted()) query.orderBy(...)`: sin orden, el `orderBy` de la especificación se conserva.
- `SimpleJpaRepository.getCountQuery` ejecuta `query.orderBy(Collections.emptyList())` tras aplicar la
  especificación («Remove all Orders the Specifications might have applied»).

La consulta de IDs es una proyección por interfaz (`ProductId`, consulta `Tuple`) sin `DISTINCT`, así
que PostgreSQL acepta ordenar por expresiones que no están en el `SELECT`. Un test de integración fija
igualmente el comportamiento (orden, total y estabilidad entre páginas) ante futuras actualizaciones.

**Rationale**: reutiliza `findPage` (dos pasos, sin N+1), la caché (la clave ya incluye el `Sort`:
`unsorted` ≠ cualquier orden explícito) y la lista blanca actual sin otra vía de consulta.

**Alternatives considered**:
- Fragmento de repositorio con `EntityManager` y Criteria propios: control total del orden, pero
  duplica paginación y conteo sin necesidad (comportamiento verificado arriba).
- `JpaSort.unsafe` con expresión: no admite parámetros enlazados (inyección) — descartado.
- Consulta SQL nativa: duplicaría todos los filtros de `ProductSpecifications`.

## R4. Tolerancia a errores de escritura (FR-009)

**Decision**: solo en el listado público, si la búsqueda normal (con filtros) da `totalElements == 0`,
se ejecuta una segunda búsqueda «parecida» con los mismos filtros y publicados:

- Cada palabra debe coincidir con el título: las de menos de 4 letras por fragmento (`LIKE`, como
  hoy); las de 4 o más por fragmento **o** por `catalog_title_resembles(title, w)`, función SQL que
  devuelve verdadero si alguna palabra del título normalizado está a distancia de Levenshtein ≤ 1
  (`fuzzystrmatch`). La función descarta antes palabras del título con diferencia de longitud > 1 o de
  más de 255 caracteres (límite de `levenshtein`), dentro de un `CASE` para fijar el orden de
  evaluación.
- Orden por defecto: `similarity(catalog_normalize(title), :normalizedText) DESC`, luego
  `first_published_at DESC, id ASC`. Con orden explícito, el pedido.

**Verificado** (PostgreSQL 18 local, transacción revertida): `fuzzystrmatch` está disponible;
`('Berserk, Vol. 1','berserc')`, `'bersek'` (omitida) y `('Dune','rune')` (primera letra) → verdadero;
`'bezzerk'` (dos cambios) → falso; un título con una palabra de 300 caracteres no provoca error;
`('Pokémon','pokemn')` → verdadero. Una transposición (`pokemno`) cuenta como 2 y no coincide: FR-009
solo pide cambio, alta u omisión. Con la semilla actual, `berserc` devuelve los tres volúmenes de
*Berserk* (similitud igual, desempate por fecha), así que «Berserk, Vol. 1» queda entre los 3 primeros
(SC-006).

**Rationale**:
- Levenshtein garantiza exactamente «una letra cambiada, añadida u omitida» en cualquier posición; la
  similitud de trigramas no (cambiar la primera letra de una palabra de 4 letras da ~0,4).
- Solo corre cuando no hubo resultados, con filtros ya aplicados; 10 000 títulos × ~5 palabras es un
  recorrido acotado (medido en SC-003 por la quickstart).
- `fuzzystrmatch` es un módulo contrib de PostgreSQL, como `unaccent` y `pg_trgm` (V3): no es una
  dependencia Maven, no requiere ADR según III.

**Alternatives considered**: `word_similarity`/`%>` de `pg_trgm` — usa índice pero no garantiza FR-009;
corrección ortográfica con diccionario — fuera de alcance; distancia 2 para palabras largas — no pedido.

## R5. Validación y contrato de `sort` (FR-003, FR-012)

**Decision**: patrón
`^((title|price|publicationDate|createdAt)(,(asc|desc))?|relevance(,desc)?)$`, mensaje
«sort debe ser relevance, title, price, publicationDate o createdAt, opcionalmente seguido de ,asc o
,desc (relevance solo admite ,desc)». `relevance,asc` cae en el 400 actual. El valor por defecto deja de
fijarse en el constructor: se decide en `toPageable()` según haya texto.

La documentación de `listProducts` (descripción en `ProductController`, `docs/api`) describe la clave,
el orden por defecto con y sin `q`, la tolerancia y el mensaje nuevo. El cambio entra en la versión
`1.1.0` pendiente del contrato publicado (junto con 028/029): valor nuevo de `sort` (aditivo) y cambio
de orden por defecto con `q` (aceptado en la spec).

## R6. Administración (FR-010) y vigencia (FR-011)

**Decision**: `ProductAdminService.list` ya usa `ProductSpecifications.matching`, así que hereda R1 sin
cambios de código; no recibe orden por relevancia ni tolerancia. FR-011 se cumple sin cambios: la
relevancia se calcula en la lectura y la caché se invalida por generación (025).

## R7. Semilla (FR-013)

**Decision**: nueva versión `db/seed/V12__catalog_search.sql` con productos publicados que demuestran
los niveles 2–8 para la búsqueda `monster` (más el ISBN de un producto existente para el nivel 1),
`piratas` (sinopsis), `dragon ball` (serie) y `berserc` (FR-009 sobre «Berserk, Vol. 1»). Cada
producto nuevo lleva su reposición inicial de stock, como el resto de publicados, y la versión termina
con `SELECT seed.assert_invariants();`. `docs/seed-data.md` documenta las búsquedas y el orden esperado;
`SeedDataIT` comprueba la cobertura.

## R8. Rendimiento (SC-003, SC-004)

**Decision**: SC-003 se mide con el entorno de carga de 025 (`load-test/`, 10 000 productos) en
peticiones secuenciales sin caché; SC-004 con la simulación Gatling existente, cuyas búsquedas ya usan
`q` sin `sort` y por tanto pasan a ordenar por relevancia. Se añaden términos que activan la tolerancia
y palabras comunes (`de`) a la mezcla de búsqueda.

**Riesgo**: una palabra muy común obliga a calcular la relevancia de casi todo el catálogo antes del
`LIMIT`. El cálculo por fila es barato (comparaciones sobre columnas ya leídas y `EXISTS` por índice);
si SC-003 falla, se mide con `EXPLAIN ANALYZE` antes de cambiar el diseño.
