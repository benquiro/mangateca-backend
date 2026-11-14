# Quickstart: Wishlist & Back-in-Stock Alerts

**Feature**: `024-wishlist-stock-alerts` | Contrato: [contracts/wishlist.yaml](contracts/wishlist.yaml)
| Modelo: [data-model.md](data-model.md)

## Prerrequisitos

- Java 25, Docker (PostgreSQL 18 con `docker compose` y Testcontainers).
- Rama `024-wishlist-stock-alerts`.

## 1. Build y tests

```bash
./mvnw verify
```

Esperado: compila sin advertencias; pasan `ModularityTests` (módulo `wishlist` con dependencias
`catalog`, `inventory`), los unitarios de `WishlistItem`, `StockMovement.replenished()` y
`StockReplenished`, los IT de lista, pertenencia, generación de avisos (ajuste, cancelación,
expiración, concurrencia, reintento) y lectura de avisos, la seguridad (401/403/404 ajeno),
`WishlistMigrationIT`, `SeedDataIT` y `WishlistPerformanceIT`.

## 2. Arrancar con semilla

La feature añade la migración `V14` y la versión semilla `V8__wishlists.sql`. Una base local que ya
tenía la semilla la recibe al arrancar; si `SeedDataIT` o el arranque fallan por datos previos,
recrear la base (`docs/seed-data.md`, «Restablecer»).

```bash
./mvnw spring-boot:run
login() { curl -s -X POST localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d "{\"email\":\"$1\",\"password\":\"Mangateca2026!\"}" | jq -r .access_token; }
ADMIN="Authorization: Bearer $(login admin@mangateca.com)"
A="Authorization: Bearer $(login lectora@example.com)"
```

Los IDs y clientes de cada escenario están en `docs/seed-data.md`, sección «Lista de deseos y
avisos»: `D` = producto con stock, `X` = producto agotado deseado por al menos dos clientes,
`U` = producto despublicado, `C` = cliente con avisos leídos y sin leer, `E` = cliente con la lista
vacía, `Q` = producto publicado con stock que no está en ninguna lista.

## 3. Escenarios

| # | Petición | Esperado |
|---|----------|----------|
| 1 | `$A`: `GET /api/v1/users/me/wishlist-items` | `D` con `price` y `available: true`; *The Walking Dead, Vol. 1* (agotado) con `price` y `available: false`; `U` sin `price` y `available: false`; más recientes primero; sin unidades de stock. |
| 2 | `$A`: `PUT /api/v1/users/me/wishlist-items/{Q}` | 204; `Q` aparece primero en el paso 1 con su `addedAt`. |
| 3 | Repetir el paso 2 | 204; `addedAt` de `Q` no cambia. |
| 4 | `$A`: `PUT …/wishlist-items/{U}` · `PUT …/wishlist-items/{borrador}` · `PUT …/wishlist-items/{uuid aleatorio}` | 404 · 404 · 404. |
| 5 | `$A`: `GET /api/v1/users/me/wishlist-product-ids?productId={D}&productId={Q}&productId={uuid aleatorio}` | `{productIds: [D, Q]}` (sin orden), sin error. Sin `productId` o con 101 => 400 en `productId`. |
| 6 | `$ADMIN`: `GET /api/v1/admin/products/{X}/stock` y `POST /api/v1/admin/products/{X}/stock-movements` `{delta: 5, reason: RESTOCK, version: <version>}` | 201 inmediato. |
| 7 | Cada cliente de `X`: `GET /api/v1/users/me/restock-alerts` | En menos de 1 minuto, un aviso nuevo de `X` con título, portada, `available: true`, `read: false` y `createdAt` del ajuste. Un cliente sin `X` en su lista (p. ej. `E`) no recibe nada. |
| 8 | `$ADMIN`: otro `RESTOCK` de `X` | Ningún aviso nuevo (no estaba agotado). |
| 9 | `$ADMIN`: `LOSS` hasta dejar `X` en 0 y otro `RESTOCK` | Un segundo aviso de `X` por cliente. |
| 10 | Cliente `C`: `GET /api/v1/users/me/restock-alerts/unread-count` | El número de avisos sin leer de la semilla. |
| 11 | Cliente `C`: `PUT /api/v1/users/me/restock-alerts/{id}/read-status` `{read: true}` | 204; el recuento baja en 1. Repetir => 204 sin cambios. `{read: false}` => 400 en `read`. |
| 12 | `$A`: `PUT …/restock-alerts/{id de un aviso de C}/read-status` `{read: true}` | 404. |
| 13 | Cliente `C`: `PUT /api/v1/users/me/restock-alerts/read-status` `{read: true}` | 204; el recuento queda en 0. |
| 14 | Un cliente de `X`: `DELETE /api/v1/users/me/wishlist-items/{X}` dos veces; luego dejar `X` en 0 y reponer | 204 · 204; ese cliente no recibe aviso nuevo de `X`; el otro sí. |
| 15 | Cliente `E`: `GET /api/v1/users/me/wishlist-items` | Página vacía. |
| 16 | `$ADMIN`: `GET /api/v1/users/me/wishlist-items` · sin token: `GET /api/v1/users/me/restock-alerts` | 403 · 401. |
| 17 | `GET /api/v1/products/{X}` y `GET /api/v1/products` sin token | Mismas respuestas que antes de la feature (sin campos de lista de deseos). |

## 4. Semilla

```bash
./mvnw -Dit.test=SeedDataIT verify
```

Esperado: carga V1–V8 sobre V1–V14 y comprueba cada escenario de la sección «Lista de deseos y
avisos» y las invariantes de `seed.assert_invariants()`.
