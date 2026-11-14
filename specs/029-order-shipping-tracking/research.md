# Research: Order Shipping Tracking

**Feature**: `029-order-shipping-tracking` | **Fecha**: 2026-11-14 | **Constitución**: v8.0.0

Cada decisión sigue el formato Decisión / Motivo / Alternativas. Las referencias `archivo:línea` son
del código en la rama al empezar el plan.

## R1. Dónde vive la política de envío

- **Decisión**: `ShippingPolicy` como clase pública del paquete raíz de `cart`
  (`com.mangateca.api.cart.ShippingPolicy`), con `ShippingProperties` (`@ConfigurationProperties("mangateca.shipping")`,
  `@Validated`) en `cart.config`. `CartQueryService` la usa para el carrito y `OrderCheckoutService`
  (módulo `order`, que ya depende de `cart`) para la orden.
- **Motivo**: el carrito (FR-002) y la orden (FR-003) necesitan el mismo cálculo. `order` ya depende de
  `cart` (`order/package-info.java`: `allowedDependencies = { "catalog", "inventory", "cart" }`), y
  `cart` no puede depender de `order` sin ciclo. Una sola clase evita dos cálculos que diverjan.
- **Alternativas**: (a) módulo nuevo `shipping` para una clase y sus propiedades: un módulo más sin
  segundo uso (VII); (b) calcular en `order` y exponerlo a `cart`: ciclo `cart → order → cart`;
  (c) duplicar la fórmula en ambos módulos: dos fuentes de verdad para el dinero (II).

## R2. Fórmula, configuración y arranque

- **Decisión**: `ShippingPolicy.quote(BigDecimal productsSubtotal)` devuelve un `record ShippingQuote(productsSubtotal, shippingCost, payableTotal, missingForFreeShipping)`.
  Reglas: subtotal `0` → envío `0`, pagar `0`, falta = umbral; subtotal `>= umbral` → envío `0`, falta `0`
  (umbral inclusivo); en otro caso envío = tarifa, falta = umbral − subtotal. Propiedades:
  `mangateca.shipping.flat-rate` (`@Min(0) @Max(100000)`, por defecto `3990`) y
  `mangateca.shipping.free-threshold` (`@Positive`, por defecto `50000`), enteros CLP como `BigDecimal`
  escala 0. Un valor inválido falla el arranque (`@Validated`), probado con `ApplicationContextRunner`.
- **Motivo**: FR-001, FR-002, Assumptions (configuración inválida impide arrancar), edge cases
  (umbral inclusivo, tarifa 0).
- **Alternativas**: tabla de configuración editable: lo excluye la clarificación 2 (sin API, cambio
  con reinicio).

## R3. Persistencia del costo en la orden

- **Decisión**: migración `V19__order_shipping.sql` añade a `orders`:
  `shipping_cost NUMERIC(12,0) NOT NULL DEFAULT 0` con `CHECK (shipping_cost >= 0 AND shipping_cost < total)`
  y `products_subtotal NUMERIC(12,0) GENERATED ALWAYS AS (total - shipping_cost) STORED`. `total`
  sigue siendo lo que se cobra y reembolsa. La entidad mapea `productsSubtotal` con
  `insertable = false, updatable = false`.
- **Motivo**: FR-003 (total = subtotal + envío como invariante de esquema, no de aplicación), FR-006
  (las órdenes existentes quedan con envío `0` y subtotal = total sin backfill ni bloqueo largo:
  `ADD COLUMN ... DEFAULT 0` es metadato en PostgreSQL 11+; la columna generada se calcula una vez).
  Las semillas inmutables V4/V7/V10 insertan órdenes sin las columnas nuevas: el `DEFAULT` y la
  columna generada las mantienen válidas sin el callback `pg_temp` que necesitó la 028.
- **Alternativas**: dos columnas normales con backfill `UPDATE orders SET products_subtotal = total`:
  reescribe la tabla y rompe las semillas antiguas (columna `NOT NULL` sin valor); calcular el
  subtotal sumando líneas en cada lectura: N+1 en listados.

## R4. Total esperado al confirmar la compra

- **Decisión**: `PlaceOrderRequest.expectedTotal` pasa a significar el total a pagar (productos +
  envío). `OrderCheckoutService.place` calcula el subtotal con precios vigentes, aplica
  `ShippingPolicy` con la configuración vigente y compara `subtotal + envío` con `expectedTotal`;
  si difieren, `409 order-total-changed` como hoy (`OrderCheckoutService.java:112`).
- **Motivo**: el cliente confirma el monto que vio en el carrito (`CartResponse.total`, ahora con
  envío, FR-029). Si la tarifa o el umbral cambian entre carrito y compra (edge case), la orden no se
  crea con un monto distinto del que el cliente aceptó; el cliente relee el carrito.
- **Alternativas**: seguir comparando solo productos: el cliente podría pagar un envío que no vio
  (SC-003).

## R5. Datos del despacho: dónde se guardan

- **Decisión**: `@Embeddable Shipment(carrier, trackingNumber, shippedAt)` dentro de `Order`, en tres
  columnas nulables de `orders`: `shipment_carrier VARCHAR(20)`, `shipment_tracking_number VARCHAR(40)`,
  `shipped_at TIMESTAMPTZ`. `CHECK`: las tres nulas, o las tres presentes con `status IN ('SHIPPED','DELIVERED')`,
  carrier en la lista cerrada y guía con `~ '^[A-Za-z0-9-]{4,40}$'`.
- **Motivo**: uno como máximo por orden (Key Entities) y siempre leído con la orden: sin join ni
  N+1 en detalle ni listados. Las órdenes despachadas antes de la feature quedan con las tres nulas
  (FR-016).
- **Alternativas**: tabla `shipments` 1:1: un join más y una entidad con ciclo de vida propio que
  no tiene (VII).

## R6. Transportistas y enlace de seguimiento

- **Decisión**: `enum Carrier { CHILEXPRESS, STARKEN, CORREOS_CHILE, BLUE_EXPRESS }` con
  `displayName` y `trackingUrl(TrackingNumber)` sobre una plantilla constante por transportista. La
  guía solo admite `[A-Za-z0-9-]`, así que se inserta sin codificar. Plantillas iniciales (MUST
  verificarse contra el sitio público de cada transportista al implementar; cambiar una es un cambio
  de código sin migración):
  - Chilexpress: `https://centrodeayuda.chilexpress.cl/seguimiento/{guia}`
  - Starken: `https://www.starken.cl/seguimiento?codigo={guia}`
  - Correos de Chile: `https://www.correos.cl/web/guest/seguimiento-en-linea?codigos={guia}`
  - Blue Express: `https://www.blue.cl/seguimiento/?n_seguimiento={guia}`
- **Motivo**: FR-010 (lista cerrada con nombre y plantilla), variantes cerradas con `enum` (VII).
  El enlace se calcula al leer; no se guarda (cambiar una plantilla corrige todas las órdenes).
- **Alternativas**: tabla `carriers`: la lista es cerrada y no se edita por API.

## R7. Validación del despacho en la operación de estado

- **Decisión**: `AdminOrderStatusRequest` añade `carrier` (`String`, `@Pattern` con los cuatro
  códigos, para que un valor desconocido responda 400 en el campo, como `status`) y
  `trackingNumber` (`String`, recortado en el constructor compacto, `@Pattern("^[A-Za-z0-9-]{4,40}$")`).
  `ValidAdminStatusChangeValidator` exige ambos con `SHIPPED` y los rechaza (400 en el campo) con
  `DELIVERED` o `CANCELLED`. El comando `Advance` lleva `@Nullable ShipmentData`; `Order.ship`
  exige `Shipment` no nulo (invariante de dominio: ninguna orden llega a `SHIPPED` sin datos, SC-004).
  `TrackingNumber` es un VO `record` que recorta y valida.
- **Motivo**: FR-009, FR-011, FR-013 (400 antes que 404/409, sin cambios). Rechazar datos de despacho
  en otros estados evita ignorar en silencio un campo explícito.
- **Alternativas**: operación nueva solo para despachar: la clarificación 3 la descarta y FR-009
  prohíbe otra vía a `SHIPPED`.

## R8. Corrección del despacho

- **Decisión**: `PUT /api/v1/admin/orders/{orderId}/shipment` (sub-recurso singular, propiedad
  única de la orden, permitido por IV) con cuerpo `{carrier, trackingNumber}` (ambos obligatorios,
  mismas reglas). Orden de comprobación: 400 → 404 → 409 `order-status-conflict` si la orden no está
  `SHIPPED` → efecto. `Order.correctShipment(by, carrier, tracking, now)` devuelve si hubo cambio;
  igual a los valores vigentes → 200 sin registro, sin evento y sin correo (FR-025). Con cambio:
  guarda los datos nuevos, conserva `shippedAt` y añade una `ShipmentCorrection` inmutable
  (`shipment_corrections`: admin, momento, valores anteriores y nuevos, `sequence`). Una orden
  `SHIPPED` antes de esta feature (sin datos) MAY completarse por esta vía: anteriores nulos y
  `shippedAt` = `changedAt` de su cambio a `SHIPPED` en el historial (edge case «las entregadas no se
  pueden completar»).
- **Motivo**: FR-022–FR-025. La orden bloqueada con `findForUpdate` serializa correcciones y entregas.
- **Alternativas**: `PATCH` del recurso orden: mezcla datos de despacho con la orden completa;
  reutilizar `order_status_changes`: no es un cambio de estado.

## R9. Correo de orden enviada

- **Decisión**: `EmailType.ORDER_SHIPPED`; `ShipmentEmails` (componente de `order.application`)
  arma el `OutgoingEmail` en español, texto + HTML con valores escapados (patrón de
  `RecoveryEmails`), a `order.customerEmail`, con el ID de la orden, el nombre del transportista, la
  guía y el enlace. `AdminOrderService.advance` (a `SHIPPED`) y la corrección efectiva llaman a
  `EmailSender.send` dentro de su transacción: el envío se registra para `afterCommit`
  (`EmailSender.java:63`), así que un rechazo o rollback no envía nada (FR-019) y un fallo SMTP no
  llega al llamador (FR-020). `order` añade `"mail"` a `allowedDependencies`. Asunto y cuerpo en
  [contracts/emails.md](contracts/emails.md).
- **Motivo**: FR-018–FR-021, FR-024, SC-006. Despachos concurrentes: el bloqueo de la orden deja
  pasar uno; el otro obtiene 409 y su transacción no registra correo.
- **Alternativas**: evento de dominio escuchado por `mail`: `mail` no conoce órdenes y el canal ya
  ofrece la garantía tras commit; un listener añade indirección sin beneficio.

## R10. Auditoría

- **Decisión**: nuevo `AuditChangeType.ORDER_SHIPMENT` (recurso `ORDER`) y evento público
  `com.mangateca.api.order.OrderShipmentRecorded(orderId, @Nullable previous, current, changedBy, changedByEmail, occurredAt)`
  con valores `"<CARRIER> <guía>"` (≤ 61 caracteres, cabe en `MAX_VALUE_LENGTH = 64`). El despacho
  publica el `OrderStatusChangedByAdmin` existente y además `OrderShipmentRecorded` con anterior
  nulo; la corrección efectiva publica solo `OrderShipmentRecorded`. La migración V19 reemplaza los
  `CHECK` de `admin_audit_entries` (lista de `change_type`, anterior nulo permitido también para
  `ORDER_SHIPMENT`, tipo de recurso `ORDER`).
- **Motivo**: FR-027 (autor, orden, transportista y guía) con el mecanismo existente
  (`AdminAuditRecorder`, `@EventListener` síncrono en la misma transacción).
- **Alternativas**: meter carrier y guía en la nota del `ORDER_STATUS`: mezcla texto libre del
  administrador con datos y no audita correcciones.

## R11. Reporte de ventas

- **Decisión**: `OrderReportRepository.salesByBucketNative` suma `o.products_subtotal` en lugar de
  `o.total` (`OrderReportRepository.java:27`). El ticket promedio, derivado de ese monto, queda sin
  envío. El reporte de pendientes y el de más vendidos no cambian (el segundo ya suma líneas).
- **Motivo**: FR-008.
- **Alternativas**: restar `shipping_cost` en Java: el mismo resultado con más código.

## R12. Contrato y versión

- **Decisión** (clarificación del 2026-11-14): los cambios incompatibles que `oasdiff` detecte en el
  contrato público se reconocen en `docs/api/acknowledgements/1.1.0.md`, junto a los de la 028, y la
  1.1.0 se publica con ambas features. El cambio de significado de `total` (carrito y orden) no es
  detectable por `oasdiff`; se documenta en la descripción de los campos, en
  `src/main/resources/openapi/guide.md` y en el registro de cambios. El archivo de reconocimiento no
  admite líneas sin cambio detectado (`Changelog.evaluate` las marca como obsoletas). La operación de
  estado de administración no forma parte del contrato público de la 026; su cambio se documenta en
  OpenAPI y en `guide.md`.
- **Motivo**: FR-029 y FR-007 de la 026 (MAYOR = ruta `/api/v1`).
- **Alternativas**: 2.0.0 bajo `/api/v1` (contradice la 026) o `/api/v2` (fuera de alcance).

## R13. Lecturas y N+1

- **Decisión**: listados (cliente y admin) leen `shipping_cost`, `products_subtotal` y el despacho
  embebido de la misma fila: sin consultas nuevas. El detalle admin carga `shipmentCorrections`
  (`@OneToMany` LAZY, `@OrderBy("sequence")`) con una consulta más, solo en detalle de una orden. El
  detalle del cliente no las carga.
- **Motivo**: IV (sin N+1), FR-023 (solo el admin ve el historial).

## R14. Semilla

- **Decisión**: `db/seed/V11__order_shipping.sql` con órdenes nuevas (IDs según el patrón de
  `docs/seed-data.md`): con envío en `PENDING_PAYMENT`, `PAID`, `SHIPPED`, `DELIVERED` y `CANCELLED`
  con reembolso por el total con envío; una con envío gratis por umbral; una `SHIPPED` por cada
  transportista; una `DELIVERED` con despacho; una `SHIPPED` con una corrección y sus dos entradas de
  auditoría `ORDER_SHIPMENT`. Las órdenes de V4/V10 son las «antiguas» (envío 0, sin despacho).
  `seed.assert_invariants()` se reemplaza para comprobar envío y despacho coherentes con el estado y
  correcciones solo en órdenes con despacho. `docs/seed-data.md` añade «Envío y seguimiento».
- **Motivo**: FR-028, SC-008 y la regla de semillas de `CLAUDE.md`.
