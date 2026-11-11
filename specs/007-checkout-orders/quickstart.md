# Quickstart: Checkout & Orders

Guía de validación de punta a punta. Contrato: [contracts/openapi.yaml](contracts/openapi.yaml);
modelo: [data-model.md](data-model.md).

## Requisitos

- Docker en ejecución (Testcontainers y `spring-boot-docker-compose` en `dev`).
- Java 25 vía `./mvnw`.

## 1. Tests automatizados

```bash
./mvnw -q test -Dtest='ModularityTests'                                  # límites: order → {catalog, inventory, cart}
./mvnw -q test -Dtest='OrderTests,OrderStatusTests,OrderLineTests,ShippingAddressTests,StockLevelReservationTests'
./mvnw -q verify -Dit.test='Order*IT,FlywayMigrationIT,StockHistoryIT'  # escenarios, seguridad, concurrencia
./mvnw -q verify                                                         # suite completa (SC-007)
```

Esperado: todo en verde; `ModularityTests` falla si `inventory` o `cart` importan `order`.

## 2. Flujo manual (perfil `dev`)

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

1. **Preparar** (ADMIN): publicar P1 (precio 1050) y P2 (precio 300) y ajustar su stock a 5 cada uno
   (rutas de la 004 y la 005).
2. **Carrito** (CUSTOMER): `POST /api/v1/carts/me/items` con 2 × P1 y 3 × P2; `GET /api/v1/carts/me`
   → `total = 3000`.
3. **Crear orden**: `POST /api/v1/orders` con `{"expectedTotal": 3000, "shippingAddress": {...}}`
   → 201, `status = PENDING_PAYMENT`, `paymentDeadline = createdAt + 30 min`.
   Comprobar: `GET /api/v1/carts/me` vacío; `GET /api/v1/admin/products/{id}/stock` da 3 y 2;
   `GET /api/v1/admin/products/{id}/stock-movements` muestra un movimiento `ORDER` con `orderId`.
4. **Pago rechazado**: `POST /api/v1/orders/{id}/payments` con `{"paymentToken": "tok_declined"}`
   → 409 `payment-declined`; la orden sigue `PENDING_PAYMENT` con un intento `DECLINED`.
5. **Pago aprobado**: mismo endpoint con `{"paymentToken": "tok_visa"}` → 200, `status = PAID`, un
   intento `APPROVED` por 3000; el stock no cambia.
6. **Historial**: `GET /api/v1/orders?status=PAID` → la orden; `GET /api/v1/orders/{id}` → líneas,
   dirección, `statusHistory` (PENDING_PAYMENT, PAID) e intentos sin `paymentToken`.
7. **Despacho** (ADMIN): `PUT /api/v1/admin/orders/{id}/status` `{"status":"SHIPPED"}` y luego
   `DELIVERED` → 200; `{"status":"CANCELLED"}` → 400 en `status`.
8. **Cancelación** (CUSTOMER): crear otra orden y `PUT /api/v1/orders/{id}/status`
   `{"status":"CANCELLED"}` → 200, motivo `CUSTOMER`; el stock vuelve; historial con `RELEASE`.
9. **Expiración**: crear una orden y no pagarla; tras 30–31 minutos aparece `CANCELLED` / `EXPIRED`
   y el stock vuelve (en tests se valida con `MutableClock` y `OrderExpirationService.expireDue()`).

## 3. Seguridad rápida

- Sin token en `POST /api/v1/orders` → 401.
- Token ADMIN en `POST /api/v1/orders` con cuerpo inválido → 403.
- Token CUSTOMER en `GET /api/v1/admin/orders` → 403.
- Cliente B con el ID de una orden de A en `GET`, `POST …/payments` o `PUT …/status` → 404.

## 4. Contrato

Con la app en `dev`, comparar `GET /v3/api-docs` con [contracts/openapi.yaml](contracts/openapi.yaml)
y el historial de movimientos con
[contracts/inventory-movements-delta.yaml](contracts/inventory-movements-delta.yaml).
