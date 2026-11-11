# Data Model: Checkout & Orders

**Feature**: `007-checkout-orders` | **Migración**: `V7__create_orders.sql` (V1–V6 intactas)

Dinero en CLP: `NUMERIC(12,0)` en BD, `BigDecimal` escala 0 en dominio, `long` en DTO (research R10).
Enums como `VARCHAR` con `CHECK` (igual que 005/006).

## 1. `orders` — agregado `Order` (`@Entity(name = "CustomerOrder")`)

| Columna | Tipo | Reglas |
|---------|------|--------|
| `id` | `UUID` PK | Generado en la aplicación |
| `customer_id` | `UUID NOT NULL` | `sub` del token; sin FK (R4) |
| `customer_email` | `VARCHAR(254) NOT NULL` | Claim `email` del token al crear |
| `status` | `VARCHAR(16) NOT NULL` | `CHECK IN ('PENDING_PAYMENT','PAID','SHIPPED','DELIVERED','CANCELLED')` |
| `cancellation_reason` | `VARCHAR(10) NULL` | `CHECK IN ('CUSTOMER','EXPIRED')`; `CHECK ((status = 'CANCELLED') = (cancellation_reason IS NOT NULL))` |
| `total` | `NUMERIC(12,0) NOT NULL` | `CHECK (total > 0)` |
| `total_quantity` | `INTEGER NOT NULL` | `CHECK (total_quantity > 0)` |
| `ship_recipient` | `VARCHAR(100) NOT NULL` | `ShippingAddress` embebida (R13) |
| `ship_street` | `VARCHAR(150) NOT NULL` | |
| `ship_additional_info` | `VARCHAR(150) NULL` | |
| `ship_commune` | `VARCHAR(80) NOT NULL` | |
| `ship_region` | `VARCHAR(80) NOT NULL` | |
| `ship_phone` | `VARCHAR(20) NOT NULL` | |
| `created_at` | `TIMESTAMPTZ NOT NULL` | |
| `payment_deadline` | `TIMESTAMPTZ NOT NULL` | `= created_at + 30 min`; `CHECK (payment_deadline > created_at)` |
| `updated_at` | `TIMESTAMPTZ NOT NULL` | Cada transición |

Índices:

- `orders_customer_created_idx (customer_id, created_at DESC, id DESC)` — listado del cliente.
- `orders_status_created_idx (status, created_at DESC, id DESC)` — listado de administración con filtro.
- `orders_created_idx (created_at DESC, id DESC)` — listado de administración sin filtro.
- `orders_pending_deadline_idx (payment_deadline) WHERE status = 'PENDING_PAYMENT'` — expiración (R7).

Invariantes del agregado (dominio, sin setters):

- `Order.place(id, customer, email, address, List<OrderLine>, Instant now)`: al menos 1 línea, sin
  productos repetidos; calcula `total` y `totalQuantity`; estado `PENDING_PAYMENT`;
  `paymentDeadline = now + Order.PAYMENT_WINDOW (30 min)`; añade el primer `OrderStatusChange`.
- `isPaymentOverdue(now)`: `status == PENDING_PAYMENT && !now.isBefore(paymentDeadline)`.
- `markPaid(now)`, `cancel(CancellationReason, now)`, `ship(now)`, `deliver(now)`: validan con
  `OrderStatus.canTransitionTo`; si no, `OrderTransitionException`. Cada una actualiza `updatedAt` y
  añade un `OrderStatusChange`.
- `recordPayment(PaymentAttempt)`: solo en `PENDING_PAYMENT`; un `APPROVED` exige pasar a `PAID` en la
  misma operación; nunca un segundo `APPROVED`.

### Transiciones (FR-016)

```text
PENDING_PAYMENT ──pago aprobado──▶ PAID ──admin──▶ SHIPPED ──admin──▶ DELIVERED (final)
       │
       └──cliente / expiración──▶ CANCELLED (final; libera stock una vez)
```

Cualquier otra transición → `OrderTransitionException` → 409 `order-status-conflict`.

## 2. `order_lines` — `OrderLine` (copia congelada, FR-003)

| Columna | Tipo | Reglas |
|---------|------|--------|
| `id` | `UUID` PK | |
| `order_id` | `UUID NOT NULL` | FK `orders(id) ON DELETE CASCADE` |
| `position` | `INTEGER NOT NULL` | `CHECK (position > 0)`; orden del carrito; único `(order_id, position)` |
| `product_id` | `UUID NOT NULL` | Sin FK (R12); único `(order_id, product_id)` |
| `title` | `VARCHAR(300) NOT NULL` | Título vigente al crear (mismo máximo que `products.title`) |
| `unit_price` | `NUMERIC(12,0) NOT NULL` | `CHECK (unit_price > 0)` |
| `quantity` | `INTEGER NOT NULL` | `CHECK (quantity BETWEEN 1 AND 10)` (límite de línea de la 006) |
| `subtotal` | `NUMERIC(12,0) NOT NULL` | `CHECK (subtotal = unit_price * quantity)` |

Índice: el único `(order_id, position)` cubre la carga del detalle.

## 3. `order_status_changes` — `OrderStatusChange` (inmutable, FR-017)

| Columna | Tipo | Reglas |
|---------|------|--------|
| `id` | `UUID` PK | |
| `order_id` | `UUID NOT NULL` | FK `orders(id) ON DELETE CASCADE` |
| `sequence` | `INTEGER NOT NULL` | 1, 2, 3…; único `(order_id, sequence)`; ordena el historial |
| `status` | `VARCHAR(16) NOT NULL` | Mismo `CHECK` que `orders.status` |
| `cancellation_reason` | `VARCHAR(10) NULL` | Mismo `CHECK` de coherencia que `orders` |
| `changed_at` | `TIMESTAMPTZ NOT NULL` | |

La creación registra `sequence = 1, status = PENDING_PAYMENT`.

## 4. `payment_attempts` — `PaymentAttempt` (inmutable, FR-010)

| Columna | Tipo | Reglas |
|---------|------|--------|
| `id` | `UUID` PK | |
| `order_id` | `UUID NOT NULL` | FK `orders(id) ON DELETE CASCADE` |
| `result` | `VARCHAR(10) NOT NULL` | `CHECK IN ('APPROVED','DECLINED')` |
| `amount` | `NUMERIC(12,0) NOT NULL` | `= orders.total`; `CHECK (amount > 0)` |
| `gateway_reference` | `VARCHAR(64) NOT NULL` | Referencia de la pasarela |
| `attempted_at` | `TIMESTAMPTZ NOT NULL` | |

Índices: `payment_attempts_order_idx (order_id, attempted_at)`;
`payment_attempts_one_approved_uk UNIQUE (order_id) WHERE result = 'APPROVED'` (FR-011, respaldo).
Sin columnas del medio de pago: el `paymentToken` nunca se persiste.

## 5. `stock_movements` (feature 005) — cambios aditivos (FR-022, FR-027)

```sql
ALTER TABLE stock_movements
    ALTER COLUMN admin_id DROP NOT NULL,
    ALTER COLUMN admin_email DROP NOT NULL,
    ADD COLUMN order_id UUID,
    DROP CONSTRAINT stock_movements_reason_ck,
    ADD CONSTRAINT stock_movements_reason_ck
        CHECK (reason IN ('RESTOCK', 'CORRECTION', 'LOSS', 'ORDER', 'RELEASE')),
    ADD CONSTRAINT stock_movements_origin_ck CHECK (
        (reason IN ('RESTOCK', 'CORRECTION', 'LOSS')
            AND admin_id IS NOT NULL AND admin_email IS NOT NULL AND order_id IS NULL)
     OR (reason IN ('ORDER', 'RELEASE')
            AND admin_id IS NULL AND admin_email IS NULL AND order_id IS NOT NULL));
```

- `ORDER`: `delta < 0`; `RELEASE`: `delta > 0` (el `CHECK` existente ya impide 0).
- Los movimientos existentes cumplen el `CHECK` nuevo (todos son de administrador).
- `StockMovement`: `reason` pasa a `MovementReason`; `adminId`/`adminEmail` `@Nullable`; `orderId`
  `@Nullable`. Fábricas: `record(...)` (ajuste, sin cambios de firma) y `forOrder(...)` (reserva y
  liberación).

## 6. `stock_levels` (feature 005) — sin cambios de esquema

Comportamiento nuevo del agregado `StockLevel`:

- `reserve(int quantity, UUID orderId, Clock)`: `quantity` en 1..10 × líneas (> 0); resultado ≥ 0 o
  `InsufficientStockException`; movimiento `ORDER` con `delta = -quantity`.
- `release(int quantity, UUID orderId, Clock)`: `quantity > 0`; resultado ≤ `Integer.MAX_VALUE`;
  movimiento `RELEASE` con `delta = +quantity`.
- Ambos: `updatedAt = now`, `stockVersion = version + 1` en el movimiento; Hibernate incrementa
  `@Version` al hacer flush (FR-023).

## 7. Tipos públicos nuevos entre módulos

| Módulo | Tipo | Forma |
|--------|------|-------|
| `cart` | `CartCheckout` (clase) | `List<CartCheckoutItem> drain(UUID customerId)` — `MANDATORY` |
| `cart` | `CartCheckoutItem` (record) | `(UUID productId, int quantity)` |
| `inventory` | `InventoryReservations` (clase) | `ReservationResult reserve(UUID orderId, Map<UUID,Integer>)`, `void release(UUID orderId, Map<UUID,Integer>)` — `MANDATORY` |
| `inventory` | `ReservationResult` (sealed) | `Reserved()` · `Shortage(Set<UUID> outOfStock, Set<UUID> insufficient)` |

`Shortage` no expone cantidades: `order` solo necesita el estado de cada línea (FR-002).

## 8. Records de aplicación de `order` (no persistidos)

- `PlaceOrderCommand(UUID customerId, String customerEmail, BigDecimal expectedTotal, ShippingAddress address)`.
- `PayOrderCommand(UUID customerId, UUID orderId, String paymentToken)`.
- `PaymentResult` (sealed, puerto): `Approved(String reference)` · `Declined(String reference)`.
- `OrderSummary(id, createdAt, status, total, totalQuantity, customerId, customerEmail)`: siempre
  con el cliente; la respuesta del cliente lo omite (DTO propio) y la de administración lo incluye.
- `OrderDetail(summary…, lines, shippingAddress, paymentDeadline, @Nullable cancellationReason, statusHistory, paymentAttempts)`.
- `UnpurchasableLine(UUID productId, LineStatus status)` con `LineStatus {UNAVAILABLE, OUT_OF_STOCK, INSUFFICIENT_STOCK}`.
