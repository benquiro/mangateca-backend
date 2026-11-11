# Data Model: Order Management (admin)

**Feature**: `008-order-management-admin` | **Migración**: `V8__order_admin_management.sql`
(V1–V7 intactas)

Amplía el modelo de la 007 ([data-model de la 007](../007-checkout-orders/data-model.md)). Solo se
describe lo que cambia.

## 1. Order (agregado, cambios)

| Cambio | Detalle |
|--------|---------|
| Motivo `ADMIN` | `CancellationReason { CUSTOMER, EXPIRED, ADMIN }` (ADMINISTRADOR en la spec) |
| Colección `refunds` | `@OneToMany(mappedBy = "order", cascade = ALL, LAZY)`; expuesta como `Optional<Refund> getRefund()` (research R5) |
| `ship(AdminActor by, @Nullable StatusNote note, Instant now)` | Reemplaza `ship(now)`; misma transición `PAID → SHIPPED` |
| `deliver(AdminActor by, @Nullable StatusNote note, Instant now)` | Reemplaza `deliver(now)`; `SHIPPED → DELIVERED` |
| `cancelByAdmin(AdminActor by, StatusNote note, @Nullable String refundReference, Instant now)` | Nuevo, ver reglas |
| `approvedPayment()` | `Optional<PaymentAttempt>`: el intento `APPROVED` (como máximo uno, 007) |

**Reglas de `cancelByAdmin`** (Constitución II; si alguna falla lanza `OrderTransitionException` o
`IllegalArgumentException` sin modificar nada):

- Estado vigente `PENDING_PAYMENT`: `refundReference` MUST ser `null`; no crea reembolso.
- Estado vigente `PAID`: `refundReference` MUST estar presente; crea `Refund` por `total` asociado a
  `approvedPayment()`.
- Cualquier otro estado: `OrderTransitionException`.
- En ambos casos: `status = CANCELLED`, `cancellationReason = ADMIN`, `updatedAt = now` y un
  `OrderStatusChange` con el actor y la nota.

`cancel(CUSTOMER|EXPIRED, now)` y `OrderStatus.canTransitionTo` **no cambian** (research R2).

**Invariantes nuevas**: como máximo un `Refund`; si existe, la orden está `CANCELLED` con motivo
`ADMIN` y tiene un pago aprobado; nunca un pago aprobado posterior a la cancelación (heredado de
`recordPayment`, que exige `PENDING_PAYMENT`).

## 2. OrderStatusChange (cambios)

| Campo | Tipo | Nulo | Regla |
|-------|------|------|-------|
| `adminId` | `UUID` | sí | Presente solo en cambios hechos por un administrador |
| `adminEmail` | `String` (≤ 254) | sí | Nulo junto con `adminId`; correo del token al momento del cambio |
| `note` | `String` (1–500) | sí | Solo con `adminId`; ya recortada |
| `cancellationReason` | `CancellationReason` | sí | Admite `ADMIN` |

Sigue siendo inmutable. Los cambios del cliente y del sistema (creación, pago, cancelación del cliente,
expiración) y todos los anteriores a esta feature tienen los tres campos nulos (FR-014).

## 3. Refund (nueva entidad)

| Campo | Tipo | Nulo | Regla |
|-------|------|------|-------|
| `id` | `UUID` | no | Generado |
| `order` | `Order` | no | Única por orden |
| `paymentAttempt` | `PaymentAttempt` | no | El intento `APPROVED` de la orden; único |
| `amount` | `BigDecimal` (escala 0) | no | `> 0`; igual al `total` de la orden (sin parciales) |
| `gatewayReference` | `String` (1–64) | no | Referencia del reembolso de la pasarela |
| `refundedAt` | `Instant` | no | Instante del reembolso |

Inmutable. Fábrica package-private usada solo por `Order.cancelByAdmin`.

## 4. Value objects nuevos (`order.domain`, `record`)

- **`AdminActor(UUID id, String email)`**: ambos obligatorios; `email` no en blanco, ≤ 254.
- **`StatusNote(String value)`**: el constructor compacto recorta con `strip()`; vacío o > 500 →
  `IllegalArgumentException` (FR-003).

## 5. Vistas de aplicación (cambios)

- **`OrderDetail.StatusChange`**: + `@Nullable String note`, `@Nullable String adminEmail`.
- **`OrderDetail`**: + `@Nullable RefundView refund` (`amount`, `gatewayReference`,
  `paymentGatewayReference`, `refundedAt`).
- **`OrderSearchCriteria`** (nuevo, `record`): `Set<OrderStatus> statuses` (vacío = todos),
  `@Nullable String customer`, `@Nullable LocalDate from`, `@Nullable LocalDate to`; el constructor
  compacto copia el conjunto y rechaza `from > to`.
- **`AdminStatusChangeCommand`** (nuevo, `sealed`):
  - `Advance(UUID orderId, OrderStatus target, @Nullable String note, AdminActor by)` — `SHIPPED` o
    `DELIVERED`.
  - `Cancel(UUID orderId, OrderStatus expectedStatus, String note, AdminActor by)` —
    `expectedStatus ∈ {PENDING_PAYMENT, PAID}` (research R3).

## 6. Transiciones (resumen)

| Desde | Hacia | Quién | Efectos |
|-------|-------|-------|---------|
| `PENDING_PAYMENT` | `CANCELLED` (`ADMIN`) | Administrador | Libera stock (LIBERACION por línea) |
| `PAID` | `CANCELLED` (`ADMIN`) | Administrador | Reembolso por el total + libera stock |
| `PAID` | `SHIPPED` | Administrador | Autor y nota opcional |
| `SHIPPED` | `DELIVERED` | Administrador | Autor y nota opcional |
| `PENDING_PAYMENT` vencida | `CANCELLED` (`EXPIRED`) | Sistema (perezosa en la cancelación) | Libera stock; la solicitud responde 409 |
| `SHIPPED`, `DELIVERED`, `CANCELLED` | `CANCELLED` | — | 409, sin cambios |

## 7. Migración `V8__order_admin_management.sql`

```text
orders
  - orders_cancellation_reason_ck: IN ('CUSTOMER', 'EXPIRED', 'ADMIN')   (DROP + ADD)

order_status_changes
  + admin_id    UUID          NULL
  + admin_email VARCHAR(254)  NULL
  + note        VARCHAR(500)  NULL
  - order_status_changes_cancellation_reason_ck: IN ('CUSTOMER', 'EXPIRED', 'ADMIN')   (DROP + ADD)
  + order_status_changes_admin_ck: (admin_id IS NULL) = (admin_email IS NULL)
  + order_status_changes_note_ck:  note IS NULL OR (admin_id IS NOT NULL AND char_length(note) BETWEEN 1 AND 500)

refunds (nueva)
  id                 UUID PRIMARY KEY
  order_id           UUID NOT NULL  FK orders(id) ON DELETE CASCADE, UNIQUE (refunds_order_uk)
  payment_attempt_id UUID NOT NULL  FK payment_attempts(id), UNIQUE (refunds_payment_attempt_uk)
  amount             NUMERIC(12,0) NOT NULL CHECK (amount > 0)
  gateway_reference  VARCHAR(64)   NOT NULL
  refunded_at        TIMESTAMPTZ   NOT NULL
```

Sin índices nuevos en `orders` (research R10). Las filas existentes de `order_status_changes` quedan con
las columnas nuevas en `NULL` y cumplen los `CHECK`. `stock_movements` no cambia: las cancelaciones
administrativas generan `RELEASE` con `order_id` (FR-002, Key Entities).
