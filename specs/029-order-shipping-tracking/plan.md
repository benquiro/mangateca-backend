# Implementation Plan: Order Shipping Tracking

**Branch**: `029-order-shipping-tracking` | **Date**: 2026-11-14 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/029-order-shipping-tracking/spec.md`

**Constitución de referencia**: v8.0.0 (sin enmiendas).

## Summary

La tienda empieza a cobrar el envío y el despacho pasa a tener datos propios. Una política de envío
plana con umbral de envío gratis, fijada por configuración, se muestra en el carrito y se congela en
la orden al crearla; el total de la orden (lo que se cobra y se reembolsa) la incluye. Al pasar una
orden a `SHIPPED` el administrador registra transportista y guía; el cliente los ve con un enlace de
seguimiento y recibe un correo. El administrador puede corregir esos datos mientras la orden siga
enviada, con historial inmutable y auditoría.

Decisiones clave (detalle en [research.md](research.md)):

1. **Política** `ShippingPolicy` en la API pública de `cart`, usada por carrito y checkout (R1, R2).
2. **Orden**: `shipping_cost` con `DEFAULT 0` y `products_subtotal` columna generada
   (`total - shipping_cost`); `total` sigue siendo el monto cobrado y reembolsado (R3).
3. **Checkout**: `expectedTotal` = productos + envío; 409 `order-total-changed` si cambió (R4).
4. **Despacho** embebido en `orders` (`Shipment`), obligatorio por invariante de `Order.ship` (R5, R7).
5. **Transportistas** como `enum` con nombre y plantilla de enlace; guía `^[A-Za-z0-9-]{4,40}$` (R6).
6. **Corrección** `PUT /api/v1/admin/orders/{orderId}/shipment`, tabla `shipment_corrections` (R8).
7. **Correo** `ORDER_SHIPPED` por `EmailSender` dentro de la transacción (envío tras commit) (R9).
8. **Auditoría** `ORDER_SHIPMENT` vía evento `OrderShipmentRecorded` (R10).
9. **Ventas** suman `products_subtotal` (R11).
10. **Contrato**: incompatibles reconocidos en la 1.1.0 pendiente junto con la 028 (R12, clarificación).

## Technical Context

**Language/Version**: Java 25 (LTS), `--release 25`

**Primary Dependencies**: Spring Boot 4.1.2 (MVC, Security 7, Data JPA, Validation, Mail), Spring
Modulith 2.1.2, MapStruct, springdoc-openapi. **Sin dependencias nuevas.**

**Storage**: PostgreSQL 18; migración `V19__order_shipping.sql` (`orders` + 2 columnas de dinero y 3
de despacho, tabla `shipment_corrections`, `CHECK` de `admin_audit_entries`). Semilla
`db/seed/V11__order_shipping.sql`. V1–V18 y semilla V1–V10 intactas.

**Testing**: JUnit 5 + AssertJ; unitarios sin Spring (`ShippingPolicy`, `TrackingNumber`, `Carrier`,
`Order.place/ship/correctShipment`); `@SpringBootTest` + `RestTestClient` + Testcontainers
PostgreSQL y el SMTP de prueba existente; `ApplicationContextRunner` para la configuración inválida;
concurrencia de despacho con `CountDownLatch` (patrón de `AdminOrderConcurrencyIT`).

**Target Platform**: servidor Linux / contenedor OCI.

**Project Type**: web-service (monolito modular).

**Performance Goals**: sin metas nuevas; el carrito y el checkout no añaden consultas (cálculo en
memoria) y los listados leen las columnas nuevas de la misma fila.

**Constraints**: total = subtotal + envío en el 100 % de las órdenes nuevas (SC-001, `CHECK` y columna
generada); ninguna orden `SHIPPED` sin despacho desde esta feature (SC-004, dominio + `CHECK`); el
correo nunca bloquea ni revierte el despacho (SC-006); órdenes existentes con el mismo total (SC-007).

**Scale/Scope**: 1 operación nueva (corrección), 4 modificadas (carrito, crear orden, cambio de estado
admin, detalle/listados), 1 tabla nueva, 5 columnas nuevas, 1 tipo de correo, 1 tipo de auditoría, 0
módulos nuevos, 0 dependencias nuevas, 0 enmiendas.

No quedan «NEEDS CLARIFICATION»: 5 clarificaciones en la spec (una añadida en este plan, R12) y
research R1–R14.

## Constitution Check

*GATE: pasar antes de Phase 0. Re-evaluado tras Phase 1.*

| # | Regla | Cómo se cumple | Estado |
|---|-------|----------------|--------|
| I | Monolito modular; sin capas globales | Cambios en `cart`, `order`, `mail`, `audit`; sin paquetes técnicos raíz | ✅ |
| I | Límites verificados con Modulith | Nuevas dependencias permitidas: `order → mail` (se añade a `allowedDependencies`); `order → cart` ya existe; `audit → order` ya existe | ✅ |
| I | Interacción vía API pública o eventos | `ShippingPolicy` en el paquete raíz de `cart`; `EmailSender`, `OutgoingEmail`, `EmailType` públicos de `mail`; `OrderShipmentRecorded` en el paquete raíz de `order` | ✅ |
| II | Invariantes en el dominio | `Order.place` exige envío ≥ 0; `Order.ship` exige `Shipment`; `TrackingNumber` valida; `ShipmentCorrection` inmutable; reforzado con `CHECK` | ✅ |
| II | Dinero con `BigDecimal` | Tarifa, umbral, costo y totales en `BigDecimal` escala 0; columnas `NUMERIC(12,0)` | ✅ |
| II | VO para identificadores de negocio | `TrackingNumber` `record` | ✅ |
| III | Sin dependencias nuevas; APIs estables | Solo Spring y JDK existentes | ✅ |
| III | DTO, comandos, eventos, VO como `record` | `ShippingQuote`, `ShipmentData`, `OrderShipmentRecorded`, `ShipmentCorrectionRequest`, `ShipmentResponse` | ✅ |
| III | Lombok solo en entidades, sin `@Data` | `ShipmentCorrection` con `@Getter`; `Shipment` embebible con `@Getter` | ✅ |
| IV | Flyway versionado, aplicadas intactas | `V19` nueva; semilla `V11` nueva | ✅ |
| IV | `ddl-auto=validate`, sin N+1 | Despacho embebido; correcciones solo en detalle admin (1 consulta) (R13) | ✅ |
| IV | `@Transactional` en aplicación | `AdminOrderService` (despacho y corrección), `OrderCheckoutService`, `CartQueryService` (`readOnly`) | ✅ |
| IV | Rutas plurales; sub-recurso singular sin verbo | `PUT /api/v1/admin/orders/{orderId}/shipment`: propiedad única de la orden, manipulada con `PUT` | ✅ |
| IV | DTO con MapStruct; sin entidades en HTTP | `OrderMapper` y `CartMapper` mapean las vistas nuevas | ✅ |
| IV | `ProblemDetail` unificado | Sin tipos nuevos: 400 de validación y 409 `order-status-conflict` existentes | ✅ |
| IV | Listados paginados | Sin listados nuevos | ✅ |
| IV | JSpecify | Paquetes existentes `@NullMarked`; `shipment` `@Nullable` | ✅ |
| V | Deny-by-default + `@PreAuthorize` | Corrección con `hasRole('ADMIN')` en controlador y servicio; detalle del cliente filtrado por `sub` (anti IDOR, FR-017) | ✅ |
| V | Sin endpoints anónimos nuevos | Ninguno | ✅ |
| VI | Tests obligatorios | (1) Modulith + arranque; (2) unitarios de envío, totales, despacho y corrección; (3) corrección y despacho solo `ADMIN`, orden ajena 404; (4) flujo feliz carrito → orden → pago → despacho → correo → detalle | ✅ |
| VI | Testcontainers; mocks solo en I/O | PostgreSQL y SMTP reales de prueba; `Clock` fijo | ✅ |
| VI | Cero advertencias | Sin cambios del compilador | ✅ |
| VII | Sin interfaces especulativas | Ninguna interfaz nueva; `ShippingPolicy`, `ShipmentEmails` son clases concretas | ✅ |
| VII | Variantes cerradas con `enum`/`sealed` | `Carrier` enum; `AdminStatusChangeCommand` sealed existente | ✅ |
| VII | Sin requisitos no pedidos | Sin tarifas por región/peso, sin API de transportistas, sin correo de entrega, sin edición de la tarifa | ✅ |
| VII | Trade-offs documentados | Tabla siguiente | ✅ |
| Hig. | DTO con `@Valid` | `AdminOrderStatusRequest` (validador de clase extendido), `ShipmentCorrectionRequest` | ✅ |
| Hig. | Secretos por entorno | Tarifa y umbral no son secretos; defaults en `application.yaml`, override por entorno | ✅ |
| Hig. | Sin PII en logs; métricas finitas | Fallos de correo con el tipo y la clase de excepción (canal existente); `type=order_shipped` | ✅ |
| DoD | OpenAPI | Anotaciones springdoc; [contracts/shipping.yaml](contracts/shipping.yaml); `openapi/examples/cart.json` y `orders.json`, `guide.md`, `walkthroughs.json`, `docs/api/acknowledgements/1.1.0.md` y `docs/api` regenerados | ✅ |

**Resultado pre-Phase 0**: PASS. **Resultado post-Phase 1**: PASS, sin desviaciones.

Cambios de contrato existente, todos pedidos por la spec (FR-029): `total` del carrito y de la orden
incluye el envío; `SHIPPED` exige `carrier` y `trackingNumber`; campos nuevos en carrito, órdenes y
detalle.

## Evaluación de trade-offs (Principio VII)

| Elemento | Problema real que resuelve hoy | Alternativa simple descartada | Costo aceptado |
|----------|--------------------------------|-------------------------------|----------------|
| `ShippingPolicy` en la API pública de `cart` | Carrito y checkout deben calcular igual (FR-002, FR-003) sin ciclo de módulos | Módulo `shipping` nuevo (un módulo para una clase); fórmula duplicada | El envío vive junto al carrito, no junto a la orden |
| `products_subtotal` columna generada | Invariante total = subtotal + envío en BD y semillas antiguas válidas sin backfill | Dos columnas con `UPDATE` masivo y callback para semillas | Columna de solo lectura en JPA |
| `Shipment` embebido | Un despacho por orden, leído siempre con ella, sin join | Tabla `shipments` 1:1 | 3 columnas nulables en `orders` con `CHECK` todo-o-nada |
| Tabla `shipment_corrections` | Historial inmutable con valores anteriores y nuevos (FR-023) | Solo la auditoría: no se muestra en el detalle de la orden | 1 tabla y 1 consulta en el detalle admin |
| Evento `OrderShipmentRecorded` | Auditar carrier y guía (FR-027) sin que `order` conozca `audit` | Nota libre en `ORDER_STATUS` | 1 record y 1 listener |
| `ShipmentEmails` separado de `AdminOrderService` | Plantilla de texto + HTML con escapado, probada sin Spring | Plantilla dentro del servicio | 1 clase pequeña (patrón `RecoveryEmails`) |

## Project Structure

### Documentation (this feature)

```text
specs/029-order-shipping-tracking/
├── plan.md                 # Este archivo
├── research.md             # Phase 0 (R1–R14)
├── data-model.md           # Phase 1
├── quickstart.md           # Phase 1
├── contracts/
│   ├── shipping.yaml       # carrito, orden, despacho y corrección
│   └── emails.md           # correo ORDER_SHIPPED
├── checklists/requirements.md
└── tasks.md                # Phase 2 (/speckit-tasks)
```

### Source Code (repository root)

```text
src/main/resources/application.yaml                          # + mangateca.shipping.*
src/main/resources/db/migration/V19__order_shipping.sql
src/main/resources/db/seed/V11__order_shipping.sql
src/main/resources/openapi/examples/cart.json, orders.json   # campos nuevos
src/main/resources/openapi/guide.md, walkthroughs.json       # envío, despacho, cambio de total
docs/api/acknowledgements/1.1.0.md                           # + incompatibles de la 029
docs/seed-data.md                                            # + «Envío y seguimiento»
docs/api/                                                    # regenerado (026)

src/main/java/com/mangateca/api/cart/
├── ShippingPolicy.java, ShippingQuote.java       # API pública: fórmula de envío
├── config/ShippingProperties.java                # @Validated: tarifa 0–100.000, umbral > 0
├── application/CartSummary.java, CartQueryService.java
└── web/CartResponse.java, CartMapper.java

src/main/java/com/mangateca/api/mail/EmailType.java    # + ORDER_SHIPPED

src/main/java/com/mangateca/api/order/
├── package-info.java                              # + "mail" en allowedDependencies
├── OrderShipmentRecorded.java                     # evento público para auditoría
├── domain/
│   ├── Order.java                                 # shippingCost, productsSubtotal, shipment, ship, correctShipment
│   ├── Shipment.java, Carrier.java, TrackingNumber.java, ShipmentCorrection.java   # nuevos
│   └── OrderReportRepository.java                 # ventas por products_subtotal
├── application/
│   ├── OrderCheckoutService.java                  # ShippingPolicy, expectedTotal con envío
│   ├── AdminOrderService.java                     # despacho con datos, correctShipment, correo, eventos
│   ├── AdminStatusChangeCommand.java              # Advance + ShipmentData
│   ├── ShipmentData.java, CorrectShipmentCommand.java   # nuevos
│   ├── ShipmentEmails.java                        # nuevo: plantilla ORDER_SHIPPED
│   └── OrderSummary.java, OrderDetail.java        # dinero y despacho
└── web/
    ├── AdminOrderController.java                  # despacho con datos + PUT /shipment
    ├── AdminOrderStatusRequest.java, ValidAdminStatusChangeValidator.java
    ├── ShipmentCorrectionRequest.java, ShipmentResponse.java, ShipmentCorrectionResponse.java   # nuevos
    └── OrderMapper.java, OrderSummaryResponse.java, AdminOrderSummaryResponse.java,
        OrderDetailResponse.java, AdminOrderDetailResponse.java

src/main/java/com/mangateca/api/audit/
├── domain/AuditChangeType.java                    # + ORDER_SHIPMENT
└── application/AdminAuditRecorder.java            # + on(OrderShipmentRecorded)

src/test/java/com/mangateca/api/
├── cart/ShippingPolicyTests.java, cart/config/ShippingPropertiesTests.java
├── order/domain/TrackingNumberTests.java, CarrierTests.java, OrderShippingTests.java
├── order/application/ShipmentEmailsTests.java
├── order/OrderShippingCostIT.java                 # US1: carrito, orden, cobro, reembolso, órdenes antiguas
├── order/OrderShipmentIT.java                     # US2-US4: despacho, detalle, correo, fallo SMTP, concurrencia
├── order/ShipmentCorrectionIT.java                # US5
├── order/OrderShipmentSecurityIT.java             # ADMIN, IDOR
└── platform/seed/SeedDataIT.java                  # + escenarios V11
```

Los tests existentes que despachan órdenes (`AdminOrderIT`, `AdminOrderConcurrencyIT`,
`AdminOrderTraceIT`, `AdminOrderControllerTests`, `SalesReportIT`, clientes de soporte) y los que
leen `total` del carrito o crean órdenes con `expectedTotal` (`OrderClient`, `OrderPlaceIT`,
`CartControllerTests`, la simulación de carga de ADR-010) se ajustan, no se duplican.

**Structure Decision**: monolito modular existente; cambios localizados en `cart`, `order`, `mail`
(1 valor de enum) y `audit` (1 valor y 1 listener).

## Escenarios semilla (feature 011)

- Añade `V11__order_shipping.sql` (research R14): órdenes con envío en cada estado; una con envío
  gratis por umbral; una `SHIPPED` por transportista; una `DELIVERED` con despacho; una `SHIPPED` con
  una corrección y su auditoría `ORDER_SHIPMENT`; una `CANCELLED` con reembolso por el total con
  envío. Las órdenes de V4/V10 cubren las «antiguas» (envío 0, sin despacho).
- Reemplaza `seed.assert_invariants()` con las comprobaciones de envío, despacho y correcciones.
- `docs/seed-data.md`: sección «Envío y seguimiento» con IDs, cuentas y qué muestra cada orden.
- `SeedDataIT`, `ApiExamplesSeedIT` y `WalkthroughsIT` MUST pasar antes del commit.

## Complexity Tracking

Sin violaciones de la Constitución que justificar.
