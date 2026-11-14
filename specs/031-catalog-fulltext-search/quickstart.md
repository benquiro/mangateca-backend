# Quickstart: Catalog Full-Text Search

**Feature**: `031-catalog-fulltext-search`

Guía de validación de extremo a extremo. Contrato: [contracts/catalog-search.yaml](contracts/catalog-search.yaml);
niveles y decisiones: [research.md](research.md); flujo: [data-model.md](data-model.md).

## 1. Prerrequisitos

```bash
docker compose down -v           # base nueva: aplica V20 y la semilla V12
./mvnw spring-boot:run           # perfil dev, semilla activa
```

## 2. Pruebas automáticas

```bash
./mvnw -Dtest='ProductSearchIT,ProductQueryServiceIT,ProductControllerTests,ProductAdminIT' test
./mvnw -Dtest=SeedDataIT test        # la semilla completa carga y cubre los escenarios nuevos
./mvnw verify                        # suite completa, incluida ApplicationModules.verify()
```

Esperado: verde. Las pruebas de 003 (`ProductSearchIT`) pasan sin cambios en sus expectativas de
coincidencia (SC-002).

## 3. Escenarios manuales (semilla)

`B=localhost:8080/api/v1/products`. Títulos esperados en [docs/seed-data.md](../../docs/seed-data.md)
§Catálogo › Búsqueda.

| # | Petición | Esperado |
|---|----------|----------|
| 1 | `curl -s "$B?q=monster" \| jq '[.content[].title]'` | Orden por niveles 2→8: título exacto, empieza por, palabra completa, parcial, autor, serie, sinopsis (US1-1, US2-4) |
| 2 | `curl -s "$B?q=<ISBN con guiones del ejemplo>"` | El producto del ISBN primero (US1-2) |
| 3 | `curl -s "$B?q=monster&size=2&page=0"`, luego `page=1`, `page=2` | Sin repetidos ni huecos respecto de la petición sin paginar (US1-3) |
| 4 | `curl -s "$B?q=monster&type=MANGA"` | Solo mangas, en orden de relevancia (US1-4) |
| 5 | `curl -s "$B?q=piratas"` | Producto encontrado solo por sinopsis (US2-1) |
| 6 | `curl -s "$B?q=ana"` | Ningún producto aparece solo por «mañana» en la sinopsis (US2-2) |
| 7 | `curl -s "$B?q=dragon%20ball"` | El volumen sin «Dragon Ball» en el título aparece (US2-3) |
| 8 | `curl -s "$B?q=berserc"` | «Berserk, Vol. 1» entre los 3 primeros (US3-1, SC-006) |
| 9 | `curl -s "$B?q=bers"` | Solo coincidencias normales, sin títulos parecidos (US3-2) |
| 10 | `curl -s "$B?q=zzqxw"` | `200`, `content: []` (US3-3) |
| 11 | `curl -s "$B?q=monster&sort=price,desc"` | Orden por precio, no por relevancia |
| 12 | `curl -s "$B?sort=relevance"` | Mismo orden que sin `sort` (`createdAt,desc`) (FR-007) |
| 13 | `curl -s -o /dev/null -w '%{http_code}' "$B?q=x&sort=relevance,asc"` | `400` con el mensaje nuevo (FR-003) |
| 14 | `curl -s "$B?q=%25_%5C%22%26%7C%21%3A"` | `200`, sin error del servidor (FR-008, SC-005) |
| 15 | `GET /api/v1/admin/products?q=piratas` con token ADMIN | Encuentra por sinopsis; orden `createdAt,desc` y sin tolerancia (FR-010) |

## 4. Índices en uso

```bash
docker compose exec postgres psql -U mangateca -d mangateca -c \
  "EXPLAIN SELECT id FROM products WHERE to_tsvector('simple', catalog_normalize(synopsis)) @@ plainto_tsquery('simple', catalog_normalize('piratas'));"
docker compose exec postgres psql -U mangateca -d mangateca -c \
  "EXPLAIN SELECT id FROM products WHERE catalog_word_match(synopsis, 'piratas');"
```

Esperado con `SET enable_seqscan = off`: ambas usan `products_synopsis_fts_idx` (comportamiento ya
verificado en research §R1; esta comprobación detecta regresiones tras aplicar `V20`).

## 5. Rendimiento (SC-003, SC-004)

Entorno de `docs/performance.md` §2 (10 000 productos publicados):

- SC-003: peticiones secuenciales sin caché con `q` y orden por relevancia (incluidas palabras comunes
  como `de` y un término que active la tolerancia); p95 < 500 ms.
- SC-004: `load-test/run.sh` con la mezcla actual (sus búsquedas ya ordenan por relevancia); p95 de
  lectura < 300 ms con 100 visitantes. Registrar el resultado en `docs/performance.md`.
