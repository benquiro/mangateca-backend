# Data Model: Payment Gateway Idempotency

Migración nueva `V18__payment_gateway_idempotency.sql`. V1–V17 intactas. Todo pertenece al módulo
`order`; ninguna tabla nueva referencia tablas de otro módulo (los clientes, solo por ID).

## 1. PaymentAttempt (existente, ampliada — tabla `payment_attempts`)

| Campo | Tipo | Cambio | Reglas |
|-------|------|--------|--------|
| `result` | `VARCHAR(10)` | CHECK amplía | `PENDING`, `APPROVED`, `DECLINED` |
| `gateway_reference` | `VARCHAR(64)` | índice único nuevo | id del pago en la pasarela (`sim_<uuid>`) |
| `gateway_idempotency_key` | `VARCHAR(64)` NULL | nueva | clave de cobro enviada (R8); NULL solo en filas anteriores a V18 |
| `resolved_at` | `TIMESTAMPTZ` NULL | nueva | instante en que pasó a final |

- `CHECK ((result = 'PENDING') = (resolved_at IS NULL))` para filas nuevas; las filas existentes
  se rellenan con `resolved_at = attempted_at` en la migración (eran finales al crearse).
- Índices:
  - existente `payment_attempts_one_approved_uk (order_id) WHERE result = 'APPROVED'` (FR-004);
  - nuevo `payment_attempts_one_pending_uk (order_id) WHERE result = 'PENDING'` (FR-005);
  - nuevo `payment_attempts_gateway_reference_uk (gateway_reference)` (búsqueda de la notificación).
- Sigue sin guardar el medio de pago.

**Estados** (FR-003):

```text
PENDING ──approve──▶ APPROVED (final)
   └─────decline──▶ DECLINED (final)
```

Las transiciones solo las ejecuta `Order` (agregado); una transición sobre un intento final lanza
`PaymentAttemptTransitionException` sin cambios (el servicio la traduce a `DUPLICATE`, R6).

## 2. Order (existente — comportamiento nuevo)

Sin columnas nuevas. Métodos que sustituyen a `recordPayment`:

| Método | Precondición | Efecto |
|--------|--------------|--------|
| `startPayment(PaymentAttempt pending)` | `PENDING_PAYMENT` y sin intento pendiente | añade el intento `PENDING` |
| `pendingPayment()` | — | `Optional<PaymentAttempt>` |
| `approvePayment(String paymentId, Instant now)` | `PENDING_PAYMENT`, intento pendiente con ese id | intento `APPROVED` y orden `PAID` (misma operación) |
| `declinePayment(String paymentId, Instant now)` | intento pendiente con ese id | intento `DECLINED`; orden sin cambios |
| `approveLatePayment(String paymentId, String refundReference, Instant now)` | orden `CANCELLED` (cualquier motivo), intento pendiente con ese id | intento `APPROVED`, `Refund` `LATE_APPROVAL` por el total; estado de la orden sin cambios |

- Precondición no cumplida → `OrderTransitionException` (estado) o `IllegalArgumentException`
  (intento inexistente), sin modificar nada.
- La expiración y las cancelaciones no tocan el intento pendiente (FR-008): queda pendiente hasta
  que la notificación lo resuelva.
- Invariantes conservadas: nunca dos aprobados; un aprobado efectivo en una orden no pagada
  siempre tiene su reembolso (SC-007).

## 3. Refund (existente, ampliada — tabla `refunds`)

| Campo | Tipo | Cambio | Reglas |
|-------|------|--------|--------|
| `reason` | `VARCHAR(20)` NOT NULL | nueva | `ADMIN_CANCELLATION` (filas existentes) o `LATE_APPROVAL` |

- `Refund.of(order, attempt, amount, reference, reason, at)`; lo crean solo `Order.cancelByAdmin`
  (`ADMIN_CANCELLATION`) y `Order.approveLatePayment` (`LATE_APPROVAL`).
- Siguen `UNIQUE (order_id)` y `UNIQUE (payment_attempt_id)`: un reembolso por orden.

## 4. PaymentIdempotencyKey (nueva — tabla `payment_idempotency_keys`)

| Campo | Tipo | Reglas |
|-------|------|--------|
| `customer_id` | `UUID` NOT NULL | PK compuesta (FR-011) |
| `idempotency_key` | `VARCHAR(64)` NOT NULL | PK compuesta; 1–64 ASCII imprimible |
| `fingerprint` | `BYTEA` NOT NULL | HMAC-SHA256, `CHECK octet_length = 32` (FR-017) |
| `status` | `VARCHAR(12)` NOT NULL | `IN_PROGRESS`, `COMPLETED` |
| `response_status` | `SMALLINT` NULL | código HTTP de la primera respuesta definitiva |
| `response_body` | `TEXT` NULL | JSON exacto devuelto (sin medio de pago: `OrderDetailResponse` o `ProblemDetail`) |
| `created_at` | `TIMESTAMPTZ` NOT NULL | retención (FR-016) |
| `locked_at` | `TIMESTAMPTZ` NOT NULL | toma de claves abandonadas (R7) |

- `CHECK ((status = 'COMPLETED') = (response_status IS NOT NULL AND response_body IS NOT NULL))`.
- Índice `(created_at)` para el borrado por retención.
- Acceso con SQL nativo (`INSERT … ON CONFLICT DO NOTHING`, `UPDATE` condicionales) desde un
  repositorio Spring Data con `@Modifying`; entidad JPA mínima solo para leer.

**Estados**:

```text
(sin fila) ──begin──▶ IN_PROGRESS ──complete──▶ COMPLETED (hasta retención)
                          └──release──▶ (sin fila)
IN_PROGRESS abandonada (> in-progress-timeout) ──begin──▶ IN_PROGRESS (tomada)
```

## 5. PaymentNotification (nueva — tabla `payment_notifications`)

| Campo | Tipo | Reglas |
|-------|------|--------|
| `id` | `UUID` PK | |
| `request_id` | `VARCHAR(64)` NOT NULL | `x-request-id` |
| `gateway_payment_id` | `VARCHAR(64)` NOT NULL | `data.id` |
| `payment_attempt_id` | `UUID` NULL, FK → `payment_attempts(id)` | NULL si `UNKNOWN` |
| `outcome` | `VARCHAR(10)` NOT NULL | `APPLIED`, `DUPLICATE`, `UNKNOWN` |
| `received_at` | `TIMESTAMPTZ` NOT NULL | |

- `CHECK ((outcome = 'UNKNOWN') = (payment_attempt_id IS NULL))`.
- Índice `(gateway_payment_id, received_at)`.
- Solo escritura desde la API; no se expone (FR-042). Solo se guardan las procesadas (FR-028):
  las rechazadas por firma (401) o formato (400) y las que responden 503 por pasarela caída no se
  guardan (solo métrica y log).

## 6. Puerto y tipos de aplicación (records / enums)

| Tipo | Forma |
|------|-------|
| `ChargeRequest` | `record(UUID orderId, BigDecimal amount, String paymentToken, String idempotencyKey)`; `toString` sin token |
| `ChargeAccepted` | `record(String paymentId)` |
| `GatewayPayment` | `record(String paymentId, GatewayPaymentStatus status)` |
| `GatewayPaymentStatus` | `enum PENDING, APPROVED, DECLINED` |
| `PayOrderCommand` | `record(UUID customerId, UUID orderId, String paymentToken, String idempotencyKey)` |
| `IdempotencyStart` | `sealed: Proceed | Replay(int status, String body) | InProgress | Mismatch` |
| `NotificationOutcome` | `enum APPLIED, DUPLICATE, UNKNOWN` |
| `RefundReason` | `enum ADMIN_CANCELLATION, LATE_APPROVAL` |

## 7. Semilla (`db/seed/V10__payment_gateway.sql`)

IDs con el patrón de `docs/seed-data.md`; números de orden siguientes al último usado.

| Escenario | Orden | Intentos | Otros |
|-----------|-------|----------|-------|
| Pendiente con pago en proceso | nueva, `PENDING_PAYMENT`, vence 30 min tras la carga | 1 `PENDING` | — |
| Pagada con notificación duplicada | nueva, `PAID` | 1 `APPROVED` | 2 `payment_notifications` (`APPLIED`, `DUPLICATE`) |
| Aprobación tardía | nueva, `CANCELLED` `EXPIRED` | 1 `APPROVED` resuelto tras la expiración | `Refund` `LATE_APPROVAL` por el total, 1 notificación `APPLIED` |

`seed.assert_invariants()` se reemplaza según research R14.
