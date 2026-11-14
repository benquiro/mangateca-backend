# Data Model: Performance & Caching del catálogo

**Feature**: `025-catalog-caching-performance` | **Fecha**: 2026-11-13

La feature **no añade tablas, columnas, entidades de negocio, estados ni eventos públicos**. El único
cambio de esquema es la migración `V15__index_review.sql`, que solo crea o retira índices (R11). Este
documento describe las estructuras en memoria y los artefactos de la prueba de carga.

## 1. Vistas en caché (records inmutables, `catalog.application`)

Se obtienen de las entidades ya cargadas por las consultas actuales (R2). Contienen exactamente los
campos que hoy publica cada respuesta HTTP, **sin** el resumen de calificaciones, que se combina
después (R4). Ningún campo depende de quién pide (FR-006).

| Vista | Campos | Respuesta HTTP que alimenta |
|-------|--------|-----------------------------|
| `ProductCard` | `id`, `title`, `type`, `authors` (`NamedView` ordenados), `price`, `coverUrl`, `series` (`NamedView`, nullable), `volumeNumber` (nullable) | `ProductSummaryResponse` |
| `ProductDetails` | Los de `ProductCard` + `synopsis`, `publisher`, `genres`, `isbn` (nullable), `language`, `pageCount`, `publicationDate` | `ProductDetailResponse` |
| `SeriesView` | Los campos de `SeriesResponse` | `SeriesResponse` (listado y detalle) |
| `NamedView` | `id`, `name` | `NamedResponse` |
| `CatalogPage<T>` | `content` (`List<T>` inmutable), `page`, `size`, `totalElements`, `totalPages` | `PageResponse<…>` |

Reglas:

- Listas copiadas con `List.copyOf` (inmutables); el orden es el de la respuesta actual.
- Una vista solo se construye para productos y series **visibles en el catálogo público**: las
  consultas actuales ya filtran por `PUBLISHED` (FR-005); un «no encontrado» lanza la excepción de
  siempre y **no** se guarda (FR-007).

## 2. Claves de caché

| Caché | Clave | Normalización |
|-------|-------|---------------|
| `catalog.product-pages` | `(generación, criterios, orden, página, tamaño)` | Criterios como record (`ProductSearchCriteria`) con texto ya normalizado; orden ya traducido (`createdAt` → `firstPublishedAt`) |
| `catalog.product-details` | `(generación, productId)` | — |
| `catalog.series-volumes` | `(generación, seriesId, página, tamaño)` | Orden fijo |
| `catalog.series-details` | `(generación, seriesId)` | — |
| `catalog.classification-pages` | `(generación, tipo, página, tamaño)` | `tipo` ∈ {GENRES, AUTHORS, PUBLISHERS, SERIES} |
| `review.product-ratings` | `(generación de calificaciones, productId)` | — |

La clave es un record (`equals`/`hashCode` por valor). Las peticiones inválidas fallan en la
validación web antes de llegar a la caché (FR-007).

## 3. Generaciones (R3)

| Grupo | Dueño | Incrementa tras commit de | Cachés |
|-------|-------|---------------------------|--------|
| Catálogo | `catalog.application.CatalogCache` | `ProductAdminService`: `create`, `replace`, `changeStatus`, `delete`; `ClassificationAdminService`: `create*`, `rename*`/`updateSeries`, `delete*` | Las cinco `catalog.*` |
| Calificaciones | `review.application.RatingCache` | `ReviewAuthorService`: `create`, `edit`, `delete`; `ReviewModerationService.changeStatus` | `review.product-ratings` |

- Valor inicial 0 al arrancar; vive en memoria (una instancia, supuesto de la spec).
- Sin transacción activa, el incremento es inmediato.
- Una transacción revertida no incrementa (FR-004).

## 4. Configuración

| Propiedad | Defecto | Efecto |
|-----------|---------|--------|
| `spring.cache.type` | (sin fijar → Caffeine autodetectado) | `none` desactiva la caché (FR-010b); `application-test.yaml` la fija en `none` (R7) |
| `mangateca.cache.time-to-live` | `10m` | Caducidad máxima por entrada (FR-009, R6) |

Tamaños máximos: fijos en código (R6).

## 5. Datos de la prueba de carga (`load-test/`, fuera de la semilla)

| Conjunto | Volumen | Notas |
|----------|---------|-------|
| Productos publicados | 10.000 | n = 1–10.000 (escasos = 1–20); con autores, géneros, editorial; ~60 % en series (series 1–50 con ≥ 3 volúmenes publicados); títulos de un vocabulario fijo; precios y fechas variados |
| Productos no publicados | 500 | n = 10.001–10.500; borradores y despublicados, para comprobar que no aparecen |
| Autores / géneros / editoriales / series | 2.000 / 30 / 50 / 1.000 | Nombres únicos normalizados |
| Stock | 1 nivel + 1 movimiento inicial por producto | 9.980 con 1.000.000 de unidades; 20 «escasos» con 5 |
| Clientes | 2.000 | Rol `CUSTOMER`, contraseña de la semilla, una dirección cada uno |
| Reseñas visibles | 100.000 | Repartidas en ~5.000 productos; autores = clientes de carga |

Invariantes que el script respeta: los de las migraciones (claves, únicas, `CHECK`) y la coherencia de
stock (`cantidad = suma de movimientos`). Las reseñas de carga no exigen compra recibida: se insertan
por SQL solo para dar volumen a las consultas de calificaciones.

## 6. Informe de carga (artefacto, no persistido en la base)

Cada ejecución de `load-test/run.sh` deja el informe HTML de Gatling en
`target/gatling/<simulación>-<fecha>/` y un resumen en `target/load-test/summary.txt`. Un informe de
la feature (referencia o final) son **dos ejecuciones**: la mezcla completa (`buyers=0.2`) y solo
navegación (`buyers=0`, para SC-004). El resumen de ambas se copia a `docs/performance.md`:

- Fecha, commit, configuración (`users`, `duration`, `buyers`, `seed`, `spring.cache.type`, `V15`
  aplicada o no).
- Por grupo y petición: p50, p95, p99, peticiones/s, % de errores.
- En la ventana medida, que excluye el calentamiento: llamadas a la base (`pg_stat_statements`) y tasa
  de acierto agregada de las seis cachés (`n/a` sin caché).
- Resultado de `verify-stock.sql` (SC-009), veredicto de las aserciones y, con `BASELINE`, la
  comparación de SC-004.
