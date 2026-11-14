# Data Model: Order Shipping Tracking

Montos en CLP sin decimales (`NUMERIC(12,0)` / `BigDecimal` escala 0). Decisiones en
[research.md](research.md).

## 1. ShippingPolicy (módulo `cart`, API pública) — R1, R2

| Campo | Tipo | Regla |
|-------|------|-------|
| `flatRate` | `BigDecimal` | 0 ≤ x ≤ 100.000; configuración `mangateca.shipping.flat-rate` (defecto 3.990) |
| `freeThreshold` | `BigDecimal` | x > 0; configuración `mangateca.shipping.free-threshold` (defecto 50.000) |

`quote(productsSubtotal) → ShippingQuote(productsSubtotal, shippingCost, payableTotal, missingForFreeShipping)`:

| Subtotal | `shippingCost` | `payableTotal` | `missingForFreeShipping` |
|----------|----------------|----------------|--------------------------|
| 0 (sin líneas disponibles) | 0 | 0 | `freeThreshold` |
| ≥ `freeThreshold` | 0 | subtotal | 0 |
| otro | `flatRate` | subtotal + `flatRate` | `freeThreshold` − subtotal |

Configuración inválida → la aplicación no arranca.

## 2. Order (existente, módulo `order`) — R3, R5

Campos nuevos:

| Campo | Columna | Tipo | Regla |
|-------|---------|------|-------|
| `shippingCost` | `shipping_cost` | `NUMERIC(12,0) NOT NULL DEFAULT 0` | ≥ 0 y < `total`; fijo desde la creación |
| `productsSubtotal` | `products_subtotal` | `GENERATED ALWAYS AS (total - shipping_cost) STORED` | solo lectura en JPA |
| `shipment` | (embebido) | `Shipment` nulable | ver §3 |
| `shipmentCorrections` | `shipment_corrections` | `@OneToMany` LAZY, `@OrderBy("sequence")` | ver §5 |

`total` = suma de líneas + `shippingCost`; es lo que se cobra (`OrderPaymentService`) y reembolsa
(`cancelByAdmin`, `approveLatePayment`) sin cambios de código.

Cambios de comportamiento:

- `Order.place(..., lines, BigDecimal shippingCost, now)`: `shippingCost` ≥ 0 o
  `IllegalArgumentException`; `total = Σ subtotales + shippingCost`.
- `Order.ship(AdminActor by, Shipment shipment, @Nullable StatusNote note, Instant now)`: solo desde
  `PAID` (si no, `OrderTransitionException`, sin cambios); guarda `shipment` y el cambio de estado en
  la misma operación.
- `Order.deliver(...)`: sin cambios; conserva `shipment`.
- `Order.correctShipment(AdminActor by, Carrier carrier, TrackingNumber tracking, Instant now) → boolean`:
  solo en `SHIPPED` (si no, `OrderTransitionException`). Valores iguales a los vigentes → `false`,
  sin cambios. Si no, reemplaza carrier y guía, conserva `shippedAt` (o lo toma del cambio a
  `SHIPPED` del historial si la orden no tenía despacho), añade una `ShipmentCorrection` y devuelve
  `true`.

Transiciones de estado: sin cambios (`OrderStatus.canTransitionTo`).

## 3. Shipment (`@Embeddable`, nuevo) — R5

| Campo | Columna | Tipo | Regla |
|-------|---------|------|-------|
| `carrier` | `shipment_carrier` | `VARCHAR(20)` | valor de `Carrier` |
| `trackingNumber` | `shipment_tracking_number` | `VARCHAR(40)` | `^[A-Za-z0-9-]{4,40}$` tras recortar |
| `shippedAt` | `shipped_at` | `TIMESTAMPTZ` | momento del despacho; no cambia con correcciones |

`CHECK orders_shipment_ck`: las tres columnas nulas, o las tres presentes con
`status IN ('SHIPPED','DELIVERED')`, carrier en la lista y guía con el patrón.

Fábrica `Shipment.of(Carrier, TrackingNumber, Instant)`; el enlace se calcula con
`carrier.trackingUrl(trackingNumber)`, no se guarda.

## 4. Carrier (enum) y TrackingNumber (VO) — R6, R7

`Carrier`: `CHILEXPRESS` («Chilexpress»), `STARKEN` («Starken»), `CORREOS_CHILE` («Correos de
Chile»), `BLUE_EXPRESS` («Blue Express»); cada uno con su plantilla de seguimiento (research R6).

`TrackingNumber(String value)`: `record`; recorta; vacío, < 4, > 40 o con caracteres fuera de
`[A-Za-z0-9-]` → `IllegalArgumentException`.

## 5. ShipmentCorrection (entidad nueva, inmutable) — R8

Tabla `shipment_corrections`:

| Columna | Tipo | Regla |
|---------|------|-------|
| `id` | `UUID` PK | |
| `order_id` | `UUID NOT NULL` FK → `orders(id)` | índice por la FK |
| `sequence` | `INTEGER NOT NULL` | `UNIQUE (order_id, sequence)`, 1, 2… |
| `admin_id` | `UUID NOT NULL` | del token |
| `admin_email` | `VARCHAR(AdminActor.MAX_EMAIL_LENGTH) NOT NULL` | del token |
| `previous_carrier` | `VARCHAR(20)` nulable | nulo solo si la orden no tenía despacho |
| `previous_tracking_number` | `VARCHAR(40)` nulable | nulo junto con `previous_carrier` |
| `carrier` | `VARCHAR(20) NOT NULL` | lista cerrada |
| `tracking_number` | `VARCHAR(40) NOT NULL` | patrón de guía |
| `corrected_at` | `TIMESTAMPTZ NOT NULL` | |

`CHECK`: anteriores ambos nulos o ambos presentes; (anterior) ≠ (nuevo). Sin `UPDATE` ni `DELETE`
desde la aplicación (solo fábrica, sin setters).

## 6. Auditoría (módulo `audit`) — R10

- `AuditChangeType.ORDER_SHIPMENT(AuditResourceType.ORDER)`.
- Evento `OrderShipmentRecorded(UUID orderId, @Nullable String previous, String current, UUID changedBy, String changedByEmail, Instant occurredAt)`;
  valores `"<CARRIER> <guía>"`.
- `admin_audit_entries`: los `CHECK` de `change_type`, de anterior nulo y de tipo de recurso aceptan
  `ORDER_SHIPMENT` (anterior nulo permitido para el despacho).

## 7. Vistas de aplicación y DTO

| Tipo | Cambio |
|------|--------|
| `CartSummary` | + `productsSubtotal`, `shippingCost`, `payableTotal`, `missingForFreeShipping`; `total` deja de existir como nombre interno (se usa `productsSubtotal`) |
| `CartResponse` | `total` = total a pagar (con envío); + `productsSubtotal`, `shippingCost`, `missingForFreeShipping` |
| `OrderSummary` / `OrderSummaryResponse` / `AdminOrderSummaryResponse` | + `productsSubtotal`, `shippingCost`; `total` incluye envío |
| `OrderDetail` | + `ShipmentView(carrier, carrierName, trackingNumber, shippedAt, trackingUrl)` nulable y `List<CorrectionView>` |
| `OrderDetailResponse` (cliente) | + `shipment` nulable; sin correcciones |
| `AdminOrderDetailResponse` | + `shipment` nulable y `shipmentCorrections` (más antigua primero) |
| `AdminOrderStatusRequest` | + `carrier`, `trackingNumber` (obligatorios con `SHIPPED`, prohibidos con otros) |
| `ShipmentCorrectionRequest` (nuevo) | `carrier`, `trackingNumber`, ambos obligatorios |

Detalle de los esquemas en [contracts/shipping.yaml](contracts/shipping.yaml).
