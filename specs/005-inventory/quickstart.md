# Quickstart: Inventory

**Feature**: `005-inventory` | **Fecha**: 2026-11-07

Guía de validación de punta a punta. Contrato en [contracts/openapi.yaml](contracts/openapi.yaml),
modelo en [data-model.md](data-model.md), decisiones en [research.md](research.md).

## 0. Requisitos

- Docker en marcha (PostgreSQL 18 de `compose.yaml` para `dev`; Testcontainers para los tests).
- Java 25 y el Maven Wrapper del proyecto.
- Administrador inicial de la 002 configurado (`specs/002-identity-access/quickstart.md` §2).
- `curl` y `jq`.

## 1. Tests

```bash
./mvnw verify                                   # suite completa: 001–005, sin cambiar aserciones de 001–004
./mvnw test -Dtest='ModularityTests'            # inventory -> catalog solo por API pública, sin ciclos
./mvnw test -Dtest='StockLevelTests,AdjustmentReasonTests,StockMovementTests,InventoryPropertiesTests'
./mvnw verify -Dit.test='Inventory*IT,Stock*IT,DraftDeletionCascadeIT' -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false
```

Esperado: compilación sin advertencias (`-Xlint:all`), todos los tests en verde.

## 2. Migración

```bash
MANGATECA_IDENTITY_BOOTSTRAP_ADMIN_EMAIL=admin@example.com \
MANGATECA_IDENTITY_BOOTSTRAP_ADMIN_PASSWORD='cambiar-esta-clave-1' \
./mvnw spring-boot:run
```

En `docker compose exec postgres psql -U mangateca -d mangateca`:

```sql
SELECT version FROM flyway_schema_history ORDER BY installed_rank;      -- 1..5
SELECT count(*) FROM products p LEFT JOIN stock_levels s ON s.product_id = p.id
 WHERE s.product_id IS NULL;                                            -- 0: backfill completo
SELECT count(*) FROM products p JOIN stock_levels s ON s.product_id = p.id
 WHERE s.quantity <> 0 OR s.version <> 0 OR s.updated_at <> p.created_at; -- 0
```

## 3. Tokens

Como en `specs/004-catalog-admin/quickstart.md` §3 (`$ADMIN`, `$CUSTOMER`). Comprobar el claim
nuevo del token de administrador:

```bash
echo "$ADMIN" | cut -d. -f2 | tr '_-' '/+' | base64 -d 2>/dev/null | jq '{sub, roles, email}'
# email: admin@example.com
```

## 4. Escenarios manuales

Crear un producto como borrador (`POST /api/v1/admin/products`, ver la 004) y guardar `$P`.

| # | Petición | Esperado |
|---|----------|----------|
| 1 | `GET /api/v1/admin/products/$P/stock` | 200, `quantity: 0`, `lowStock: true`, `version: 0`, `updatedAt` = creación del producto (US1) |
| 2 | `POST …/$P/stock-movements` `{"delta":10,"reason":"RESTOCK","version":0}` | 201; `stock.quantity: 10`, `lowStock: false`, `version: 1`; `movement.adminEmail` = admin (US2) |
| 3 | `POST …/stock-movements` `{"delta":-3,"reason":"RESTOCK","version":1}` | 400, `errors[].field = delta` |
| 4 | `POST …/stock-movements` `{"delta":-20,"reason":"LOSS","version":1}` | 409 `insufficient-stock`; el stock sigue en 10 |
| 5 | `POST …/stock-movements` `{"delta":-1,"reason":"LOSS","version":0}` | 409 `stale-stock-version` |
| 6 | `GET …/$P/stock-movements` | 1 movimiento; tras más ajustes, el más reciente primero |
| 7 | `GET /api/v1/admin/stock-levels?lowStock=true&status=DRAFT` | Lista ordenada por cantidad; cada elemento con `title` y `status` (US4) |
| 8 | `GET /api/v1/stock-availabilities?productIds=$P` (sin token) | `[]`: el borrador no aparece (US5) |
| 9 | Publicar `$P` (`PUT /api/v1/admin/products/$P/status`) y repetir 8 | `[{"productId":"$P","available":true}]`, sin cantidades |
| 10 | `GET /api/v1/stock-availabilities?productIds=$P,$P,<uuid-inexistente>` | Un solo elemento para `$P`; nada para el inexistente |
| 11 | Despublicar `$P` y repetir 8 | `[]` |
| 12 | Repetir 1 y 2 con `$CUSTOMER` y sin token | 403 y 401 |
| 13 | Crear otro borrador con stock y movimientos, eliminarlo (`DELETE …?version=`), consultar su stock | 404; en SQL, 0 filas en `stock_levels` y `stock_movements` para ese id |

## 5. OpenAPI

`GET /v3/api-docs` (perfil `dev`) debe incluir las 4 rutas de [contracts/openapi.yaml](contracts/openapi.yaml)
con las divergencias aceptadas de su cabecera. Las rutas de la 003 y la 004 no cambian.
