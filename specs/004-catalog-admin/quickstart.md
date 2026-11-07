# Quickstart: Catalog Admin

**Feature**: `004-catalog-admin` | **Fecha**: 2026-11-07

Guía de validación de punta a punta. Contrato en [contracts/openapi.yaml](contracts/openapi.yaml),
modelo en [data-model.md](data-model.md), decisiones en [research.md](research.md).

## 0. Requisitos

- Docker en marcha (PostgreSQL 18 de `compose.yaml` para `dev`; Testcontainers para los tests).
- Java 25 y el Maven Wrapper del proyecto.
- Variables del administrador inicial de la feature 002 configuradas para el perfil `dev`
  (ver `specs/002-identity-access/quickstart.md`), para obtener un token ADMIN.

## 1. Antes de migrar: nombres duplicados en la BD de desarrollo

V4 crea índices **únicos** sobre `catalog_normalize(name)` en `genres`, `publishers` y `series`.
Si la base de desarrollo ya tiene dos nombres iguales sin mayúsculas ni tildes (p. ej. `Acción`
y `accion`, cargados a mano para probar la 003), **la migración falla** y Flyway deja V4 sin
aplicar; la aplicación no arranca.

Detectarlos (una consulta por tabla; cambie `genres` por `publishers` y `series`):

```sql
SELECT catalog_normalize(name) AS normalizado, count(*) AS n, array_agg(id) AS ids, array_agg(name) AS nombres
FROM genres
GROUP BY catalog_normalize(name)
HAVING count(*) > 1;
```

Corríjalos antes de arrancar (renombrar o borrar los sobrantes y sus filas en
`product_genres` / `products`), o recree la base de desarrollo: `docker compose down -v`.
Nota: `catalog_normalize` no recorta espacios; en la base `' Acción'` y `'Acción'` no chocan, pero
la API recorta los nombres antes de guardarlos (research R7).

## 2. Migración

```bash
./mvnw spring-boot:run          # perfil dev por defecto
```

Comprobar con `docker compose exec postgres psql -U mangateca -d mangateca`:

```sql
SELECT version FROM flyway_schema_history ORDER BY installed_rank;          -- 1, 2, 3, 4
SELECT conname FROM pg_constraint WHERE conrelid = 'products'::regclass
  AND conname IN ('products_status_ck', 'products_first_published_ck', 'products_status_check');
-- products_status_ck y products_first_published_ck; nunca products_status_check
SELECT indexname FROM pg_indexes WHERE indexname LIKE '%name_normalized_uk' OR indexname LIKE 'products_pub_%published%';
SELECT status, count(*), count(first_published_at) FROM products GROUP BY status;
-- DRAFT: count(first_published_at) = 0; PUBLISHED: igual a count(*); no queda ninguna fila UNPUBLISHED previa
```

## 3. Token de administrador y de cliente

```bash
ADMIN=$(curl -s -X POST localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"<admin>","password":"<clave>"}' | jq -r .accessToken)
# Cliente: registrar uno con POST /api/v1/auth/register y hacer login igual → $CUSTOMER
```

## 4. Escenarios manuales

Cada paso indica el resultado esperado; los IDs salen de la respuesta anterior.

1. **Seguridad** (US7, FR-021):
   - `POST /api/v1/admin/products` sin token → **401**.
   - Con `$CUSTOMER` y cuerpo válido → **403**; con cuerpo `{}` → **403** (no 400).
2. **Clasificaciones** (US1):
   - `POST /api/v1/admin/genres {"name":"Acción"}` → 201; `{"name":" accion "}` → **409**
     `classification-name-already-in-use`.
   - Dos `POST /api/v1/admin/authors {"name":"Juan Pérez"}` → dos 201 con `id` distinto.
   - `POST /api/v1/admin/publishers {"name":"Shueisha"}` → 201.
   - `POST /api/v1/admin/series {"name":"Dragon Ball"}` → **400**, `errors[].field = description`.
3. **Crear producto** (US2): `POST /api/v1/admin/products` con los IDs anteriores, ISBN
   `978-4-08-882011-8` y `"price": 9990` → **201**, `status = DRAFT`, `version = 0`,
   `firstPublishedAt = null`, `isbn = "9784088820118"`. `GET /api/v1/products/{id}` → **404**.
   - Repetir el `POST` con el mismo ISBN → **409** `isbn-already-in-use`.
   - `"coverUrl": "http://…"` → **400** `coverUrl`; `"authorIds": []` → **400** `authorIds`;
     `publisherId` inexistente → **400** `publisherId`.
4. **Publicar** (US4): `PUT /api/v1/admin/products/{id}/status {"status":"PUBLISHED","version":0}`
   → 200, `version` 1, `firstPublishedAt` fijada. El producto aparece en `GET /api/v1/products`,
   en `/api/v1/genres` y en `/api/v1/authors`; las respuestas públicas no tienen `status`,
   `version`, `createdAt`, `updatedAt` ni `firstPublishedAt` (FR-023).
   - Repetir con `"status":"PUBLISHED","version":1` → **409** `status-transition-not-allowed`.
5. **Editar con versión vieja** (US3): `PUT /api/v1/admin/products/{id}` con `"price": 12990,
   "version": 1` → 200, `version` 2, `updatedAt` posterior. Repetir con `"version": 1` → **409**
   `stale-version`; el precio público sigue 12990.
6. **Despublicar y republicar** (US4): `UNPUBLISHED` con la versión vigente → el detalle público
   da **404** y el producto desaparece del listado, la búsqueda y de los listados públicos de su
   autor y su género. `PUBLISHED` otra vez → reaparece y `firstPublishedAt` no cambia.
7. **Listado admin** (US5): `GET /api/v1/admin/products?status=DRAFT` → solo borradores;
   sin `status` → todos; `?status=FOO` → **400** `status`; sin `sort` → creados más recientes
   primero.
8. **Eliminar** (US6, FR-020): crear un segundo producto (DRAFT) y
   `DELETE /api/v1/admin/products/{id}?version=0` → **204**; sus clasificaciones siguen. Sin
   `version` → **400** `version`. Sobre el producto publicado → **409** `product-not-deletable`.
9. **Clasificación en uso** (FR-004): `DELETE /api/v1/admin/genres/{id}` del género usado →
   **409** `classification-in-use`; un género sin productos → **204**.

## 5. Tests automatizados

```bash
./mvnw verify                                       # suite completa (Surefire: *Tests y *IT)
./mvnw test -Dtest='Product*Tests,Classification*Tests,PublicationStatus*'   # dominio, sin Spring
./mvnw test -Dtest='Admin*IT,CatalogAdminMigrationIT,ModularityTests'
./mvnw test -Dtest='com.mangateca.api.catalog.**.*'                           # 003 + 004
```

Esperado: todo en verde, cero advertencias de compilación (`-Xlint:all,-processing`), los tests de
la 003 sin ningún cambio (solo cambia el soporte `CatalogTestData`).

## 6. OpenAPI

Con el perfil `dev`, `GET /v3/api-docs` debe listar las 11 rutas y 26 operaciones de
[contracts/openapi.yaml](contracts/openapi.yaml) con `bearerAuth`; las divergencias aceptadas están
en la cabecera del contrato. Las 8 rutas públicas de la 003 no cambian.

## 7. Plan de consulta de «novedades»

```sql
EXPLAIN ANALYZE SELECT id FROM products WHERE status = 'PUBLISHED'
ORDER BY first_published_at DESC, id DESC LIMIT 20;
```

Esperado: `Index Scan Backward using products_pub_first_published_idx` (sustituye a
`products_pub_created_idx` de la 003, quickstart §6 de la 003).
