# Quickstart: Shopping Cart

**Feature**: `006-shopping-cart` | **Fecha**: 2026-11-10

Guía de validación de punta a punta. Contrato en [contracts/openapi.yaml](contracts/openapi.yaml),
modelo en [data-model.md](data-model.md), decisiones en [research.md](research.md).

## 0. Requisitos

- Docker en marcha (PostgreSQL 18 de `compose.yaml` para `dev`; Testcontainers para los tests).
- Java 25 y el Maven Wrapper del proyecto.
- Administrador inicial de la 002 configurado (`specs/002-identity-access/quickstart.md` §2).
- `curl` y `jq`.

## 1. Tests

```bash
./mvnw verify                                   # suite completa: 001–006, sin cambiar aserciones de 001–005 (SC-007)
./mvnw test -Dtest='ModularityTests'            # cart -> catalog, inventory solo por API pública, sin ciclos
./mvnw test -Dtest='CartTests,CartLineStatusTests,CartSummaryTests,CartControllerTests'
./mvnw verify -Dit.test='Cart*IT' -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false
```

Esperado: compilación sin advertencias (`-Xlint:all`), todos los tests en verde.

## 2. Migración

Arrancar con `./mvnw spring-boot:run` (variables del administrador inicial como en la 005) y en
`docker compose exec postgres psql -U mangateca -d mangateca`:

```sql
SELECT version FROM flyway_schema_history ORDER BY installed_rank;   -- 1..6
\d carts                                                             -- carts_customer_id_uk
\d cart_items                                                        -- quantity 1..10, únicos y FK
```

## 3. Escenario manual

Preparación (admin): crear y publicar un producto P con precio 1050 y reponer stock 5 (rutas de la
004 y la 005). Registrar un cliente e iniciar sesión (`/api/v1/auth/register`, `/login`) y guardar
su access token en `$CUSTOMER` y el del admin en `$ADMIN`.

```bash
API=http://localhost:8080/api/v1
H=(-H "Authorization: Bearer $CUSTOMER" -H 'Content-Type: application/json')

curl -s "${H[@]}" $API/carts/me | jq                                   # items [], total 0, totalQuantity 0
curl -s "${H[@]}" -X POST $API/carts/me/items -d "{\"productId\":\"$P\",\"quantity\":2}" | jq
                                                                       # 1 línea, subtotal 2100, AVAILABLE
curl -s "${H[@]}" -X POST $API/carts/me/items -d "{\"productId\":\"$P\",\"quantity\":4}" | jq .type
                                                                       # urn:mangateca:problem:cart-insufficient-stock
curl -s "${H[@]}" -X PUT $API/carts/me/items/$P -d '{"quantity":4}' | jq .items[0].quantity   # 4
curl -s "${H[@]}" -X POST $API/carts/me/items -d "{\"productId\":\"$P\",\"quantity\":11}" | jq .errors
                                                                       # [{field: quantity, ...}]
curl -s -o /dev/null -w '%{http_code}\n' $API/carts/me                 # 401
curl -s -o /dev/null -w '%{http_code}\n' -H "Authorization: Bearer $ADMIN" \
  -H 'Content-Type: application/json' -X POST $API/carts/me/items -d '{}'   # 403
```

Despublicar P (admin) y consultar: la línea queda `UNAVAILABLE`, sin `unitPrice` ni `subtotal`, y
el total es 0. Republicar: vuelve a `AVAILABLE` con la misma cantidad.

Persistencia (SC-001): cerrar sesión, iniciar sesión de nuevo y `GET /carts/me`: mismas líneas.

Vaciar: `curl -s "${H[@]}" -X DELETE $API/carts/me/items | jq` → `items []`, total 0.

## 4. Comprobaciones finales

- `GET /v3/api-docs` contiene las 5 operaciones de `/api/v1/carts/me…`; contrastar con el contrato.
- Rutas de la 003, 004 y 005 sin cambios en `/v3/api-docs` (FR-018).
- `SELECT * FROM stock_levels` y `stock_movements` sin cambios tras usar el carrito (FR-018).
