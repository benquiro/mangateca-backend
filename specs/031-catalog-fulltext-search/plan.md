# Implementation Plan: Catalog Full-Text Search

**Branch**: `031-catalog-fulltext-search` | **Date**: 2026-11-14 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/031-catalog-fulltext-search/spec.md`

**Constitución de referencia**: v8.0.0 (sin enmiendas).

## Summary

La búsqueda del catálogo pasa de solo filtrar a ordenar por relevancia y amplía dónde busca. Cada
palabra puede coincidir, además de en el título y los autores, en el nombre de la serie (fragmento) y en
la sinopsis (palabra completa). Con texto y sin `sort`, el listado público ordena por una jerarquía de
8 niveles (ISBN, título exacto, prefijo, palabras completas, parcial, autor, serie, sinopsis). Si la
búsqueda no da nada, devuelve títulos parecidos tolerando una letra de diferencia.

Decisiones clave (detalle en [research.md](research.md)):

1. **Coincidencia**: dos ramas nuevas en el `UNION` por palabra; sinopsis con búsqueda de texto nativa
   de PostgreSQL (`to_tsvector`/`plainto_tsquery`, configuración `simple`) e índice GIN (R1).
2. **Relevancia**: entero 1..8 calculado con `CASE` en SQL; cada palabra toma su mejor nivel y el
   producto el peor (`GREATEST`) (R2).
3. **Orden**: `Pageable` sin orden = relevancia; una `Specification` fija el `ORDER BY` fuera del
   conteo; desempate `first_published_at DESC, id ASC` (R3).
4. **Tolerancia**: segunda consulta solo con total 0, Levenshtein ≤ 1 por palabra del título
   (`fuzzystrmatch`), orden por `similarity` (R4).
5. **Contrato**: `sort=relevance[,desc]`, nuevo orden por defecto con `q`; entra en la `1.1.0` pendiente (R5).
6. **Administración** hereda la coincidencia sin código nuevo (R6). **Semilla** `V12` (R7).

## Technical Context

**Language/Version**: Java 25 (LTS), `--release 25`

**Primary Dependencies**: Spring Boot 4.1.2 (MVC, Data JPA, Validation), Hibernate 7, Spring Modulith
2.1.2, MapStruct, springdoc-openapi. **Sin dependencias Maven nuevas.** Extensión de PostgreSQL
`fuzzystrmatch` (contrib, como `unaccent`/`pg_trgm`).

**Storage**: PostgreSQL 18; migración `V20__catalog_fulltext_search.sql` (extensión, 2 funciones SQL,
2 índices GIN; sin columnas). Semilla `db/seed/V12__catalog_search.sql`.

**Testing**: JUnit 5, Testcontainers PostgreSQL (`@ServiceConnection`), `@WebMvcTest`; Gatling bajo
demanda para SC-004.

**Target Platform**: servidor Linux (contenedor), API REST para SPA.

**Project Type**: web-service (monolito modular).

**Performance Goals**: p95 < 500 ms sin caché, un cliente, 10 000 productos (SC-003); p95 lectura
< 300 ms con 100 visitantes (SC-004, objetivo de 025).

**Constraints**: ningún resultado de 003 se pierde (SC-002); texto literal sin errores (SC-005); máximo
de 100 caracteres y tamaño de página sin cambios.

**Scale/Scope**: módulo `catalog` (dominio, aplicación, web), una migración, una versión semilla,
documentación de API y de semilla.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principio | Evaluación | Estado |
|-----------|-----------|--------|
| I. Monolito modular | Todo dentro de `catalog`; sin cambios de API pública del módulo ni eventos | ✅ |
| II. Integridad del dominio | Sin invariantes de negocio nuevas; `SearchText` valida en su constructor compacto (texto y palabras no vacíos) | ✅ |
| III. Stack y dependencias | Sin dependencias Maven; `fuzzystrmatch` es contrib de PostgreSQL (precedente V3, sin ADR). APIs estables: Criteria/`Specification` | ✅ |
| IV. Persistencia | Migración Flyway nueva; sin modificar aplicadas; paginación en dos pasos sin N+1; `@Transactional(readOnly = true)` en `ProductQueryService`; listados paginados con máximo | ✅ |
| IV. Contrato HTTP | Sin rutas nuevas; error de `sort` por el `ProblemDetail` actual; DTOs sin cambios | ✅ |
| V. Seguridad | Lectura anónima de catálogo ya permitida; texto como literal (escape `LIKE`, `plainto_tsquery`, parámetros enlazados) | ✅ |
| VI. Calidad | Tests de integración del orden y la coincidencia (núcleo de la feature), slice web de `sort`; `ApplicationModules.verify()` sin cambios | ✅ |
| VII. KISS/YAGNI | Ver trade-offs abajo | ✅ |
| Datos semilla (CLAUDE.md) | Escenarios nuevos en V12 y en `docs/seed-data.md` | ✅ |

### Trade-offs (VII)

**`SearchText` (record) y `ProductTextSearch` (clase final con métodos estáticos)**
1. Problema: coincidencia, relevancia y tolerancia interpretan el mismo texto (palabras, ISBN) y
   comparten las mismas ramas por campo; hoy esa interpretación vive en `matchesText`.
2. Alternativa descartada: añadir todo a `ProductSpecifications` — mezcla filtros simples con ~150
   líneas de construcción de órdenes y duplicaría el análisis del texto en tres sitios.
3. Costo: una clase y un record más en `catalog.domain`, sin interfaces ni jerarquías.

**Funciones SQL `catalog_word_match` y `catalog_title_resembles`**
1. Problema: Criteria no expresa `@@` ni recorrer las palabras del título con `levenshtein`.
2. Alternativa descartada: `FunctionContributor` de Hibernate (más infraestructura) o SQL nativo (duplica
   todos los filtros).
3. Costo: dos funciones de BD que se invocan con `cb.function`, el mismo mecanismo que `catalog_normalize`.

**Orden fijado por una `Specification`**
1. Problema: `Sort` de Spring Data no admite expresiones con parámetros.
2. Alternativa descartada: fragmento de repositorio propio (duplica paginación y conteo); `JpaSort.unsafe`
   (sin parámetros).
3. Costo: el orden depende de que el `Pageable` llegue sin orden; verificado en las fuentes de
   `spring-data-jpa` 4.1.2 (research §R3) y fijado con un test de integración.

Re-evaluación tras el diseño (Phase 1): sin violaciones; *Complexity Tracking* vacío.

## Project Structure

### Documentation (this feature)

```text
specs/031-catalog-fulltext-search/
├── plan.md              # Este archivo
├── research.md          # Phase 0
├── data-model.md        # Phase 1
├── quickstart.md        # Phase 1
├── contracts/
│   └── catalog-search.yaml
├── checklists/
└── tasks.md             # Phase 2 (/speckit-tasks)
```

### Source Code (repository root)

```text
src/main/java/com/mangateca/api/catalog/
├── domain/
│   ├── SearchText.java                 # nuevo: texto interpretado (palabras, ISBN)
│   ├── ProductTextSearch.java          # nuevo: coincidencia, relevancia, parecidos
│   └── ProductSpecifications.java      # matchesText delega; isbnOf/escape se mueven
├── application/
│   └── ProductQueryService.java        # orden por relevancia y segunda consulta de parecidos
└── web/
    ├── ProductSearchRequest.java       # patrón/mensaje de sort, orden por defecto según q
    └── ProductController.java          # descripción OpenAPI de listProducts

src/main/resources/db/
├── migration/V20__catalog_fulltext_search.sql
└── seed/V12__catalog_search.sql

src/test/java/com/mangateca/api/
├── catalog/domain/ProductSearchIT.java           # coincidencia ampliada, niveles, tolerancia
├── catalog/application/ProductQueryServiceIT.java # orden, desempate, paginación estable, sin N+1
├── catalog/application/ProductAdminIT.java        # admin hereda coincidencia, sin relevancia
├── catalog/web/ProductControllerTests.java        # sort válido/inválido, valor por defecto
└── platform/seed/SeedDataIT.java                  # cobertura de los escenarios de búsqueda

docs/
├── seed-data.md                       # §Catálogo › Búsqueda: consultas y orden esperado
├── performance.md                     # resultado SC-003/SC-004
└── api/                               # contrato 1.1.0 pendiente (changelog)
src/main/resources/openapi/            # ejemplos/walkthroughs si la semilla los afecta
load-test/ y loadtest/CatalogAndPurchaseSimulation  # términos nuevos en la mezcla de búsqueda
```

**Structure Decision**: monolito modular existente; todo el código vive en `catalog` (dominio para las
consultas, aplicación para el flujo de dos consultas, web para el contrato).

## Escenarios semilla (CLAUDE.md)

Añade (`V12__catalog_search.sql`, publicados, con reposición inicial de stock):

- Búsqueda `monster`: un producto por nivel 2–8 — título exacto «Monster», «Monster Hunter Stories»
  (prefijo), título con «monster» como palabra completa no inicial (nivel 4), título con «monster» como
  fragmento (nivel 5, p. ej. «Little Monsters»), autor «Monsterini» (6), volumen de una serie con
  «Monster» en el nombre y no en el título (7), sinopsis con la palabra «monster» (8).
- Nivel 1: ISBN de un producto existente (documentado con y sin guiones).
- `piratas`: producto encontrado solo por sinopsis; `dragon ball`: volumen sin el nombre de la serie en
  el título; `berserc` → «Berserk, Vol. 1» (FR-009); `ana` sin coincidencia por «mañana».

Modifica: `docs/seed-data.md` (§Catálogo › Búsqueda y recuento de productos) y `SeedDataIT`.

## Complexity Tracking

Sin violaciones de la Constitución.
