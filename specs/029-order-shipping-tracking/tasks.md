---
description: "Task list for 029-order-shipping-tracking"
---

# Tasks: Order Shipping Tracking

**Input**: Design documents from `/specs/029-order-shipping-tracking/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/shipping.yaml](contracts/shipping.yaml),
[contracts/emails.md](contracts/emails.md), [quickstart.md](quickstart.md)

**Constitución**: v8.0.0 (sin enmiendas)

## Reglas de esta lista

- **Tests (Principio VI)**: solo los obligatorios y los que fija el plan:
  - Unitarios sin Spring: `ShippingPolicy`, `TrackingNumber`, `Carrier`, `Order.place/ship/correctShipment`,
    `ShipmentEmails`; `ApplicationContextRunner` para `ShippingProperties` inválidas.
  - Un IT con PostgreSQL por historia que cubre cada escenario Given-When-Then de `spec.md`, más migración `V19`,
    concurrencia de despacho (`CountDownLatch`, patrón de `AdminOrderConcurrencyIT`), seguridad (`ADMIN`, IDOR) y
    semilla V11.
  - Sin tests de DTO, mappers ni getters. Sin objetivo de cobertura.
  - `OrderShippingMigrationIT` (T003) es opcional según VI; se mantiene porque protege invariantes de dinero en BD
    (`total = products_subtotal + shipping_cost`, `shipping_cost < total`) y el despacho todo-o-nada, como
    `PaymentGatewayMigrationIT` en la 028.
- `ModularityTests`, `ApiApplicationTests`, `SchemaDriftIT`, `OpenApiContractIT` y `PublicContractTests` **ya existen**
  y MUST seguir en verde en cada checkpoint. Dependencia nueva entre módulos: solo `order → mail` (T006).
- **Test-first**: dentro de cada fase, las tareas `[TEST]` van antes que la implementación que cubren y deben fallar
  (o no compilar) hasta que exista.
- **IT con HTTP**: como los IT existentes de `order` (`AdminOrderIT`, `OrderPaymentIT`): `@SpringBootTest` +
  `@AutoConfigureRestTestClient` + `@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class, …})` +
  `RestTestClient` con `OrderClient`; errores con `ProblemDetailsAssertions`; reloj con el `MutableClock` de
  `torder/support/`. Correo con el SMTP de prueba existente (soporte de `tmail/support/`, como `MailpitDeliveryIT` y los
  IT de la 012). Configuración de envío del perfil `test`: tarifa `3990`, umbral `50000` (los defaults).
- **Nombres de la API** (contrato): `GET /api/v1/carts/me` (+ `productsSubtotal`, `shippingCost`,
  `missingForFreeShipping`; `total` = productos + envío); `POST /api/v1/orders` (`expectedTotal` = productos + envío);
  `PUT /api/v1/admin/orders/{orderId}/status` (+ `carrier` en `CHILEXPRESS|STARKEN|CORREOS_CHILE|BLUE_EXPRESS`,
  `trackingNumber` `^[A-Za-z0-9-]{4,40}$` tras recortar; obligatorios con `SHIPPED`, 400 con `DELIVERED`/`CANCELLED`);
  `PUT /api/v1/admin/orders/{orderId}/shipment` (`adminCorrectOrderShipment`, cuerpo `{carrier, trackingNumber}` ambos
  obligatorios, 200 `AdminOrderDetailResponse`). Orden de comprobación en ambas: 400 → 404 → 409
  `order-status-conflict` → efecto (FR-013).
- **ProblemDetail**: sin tipos nuevos (400 de validación y 409 `order-status-conflict` / `order-total-changed`
  existentes).
- **Correo `ORDER_SHIPPED`** (contracts/emails.md): asunto `Tu pedido de Mangateca va en camino`, a
  `orders.customer_email`, enviado con `EmailSender.send` **dentro** de la transacción (sale en `afterCommit`). Logs y
  métricas solo con `type="order_shipped"` y clase de excepción, sin destinatario, asunto ni cuerpo (FR-020).
- **Archivos que no se modifican**: V1–V18, semilla V1–V10, `docs/api/published/1.0.0/`, `OrderStatus.canTransitionTo`.
- **Fuera de alcance** (spec): tarifas por región o peso, edición de tarifa/umbral por API, API de transportistas,
  envíos parciales, correo al entregar o cancelar, costo pagado al transportista.
- **Datos semilla (feature 011)**: T037–T039 MUST completarse y `SeedDataIT` MUST pasar antes del commit final.
- **Revisión**: al cerrar cada fase, `spec-reviewer` revisa el código contra spec, plan y constitución.

## Format: `- [ ] [ID] [P?] [USn?] [Tipo] Descripción — ruta(s) — requisito / escenario`

- **[P]**: no comparte archivos con otra `[P]` de la misma fase y puede ir en paralelo con ellas una vez cumplidas sus
  dependencias. **Nunca** en tareas que tocan `Order`, `AdminOrderService`, `AdminOrderController`, `OrderMapper`,
  `OrderDetail`, `OrderClient` ni `AdminOrderStatusRequest` (compartidos entre historias).
- **[USn]**: historia de `spec.md` (US1 pagar el envío, US2 despachar con transportista y guía, US3 seguimiento del
  cliente, US4 correo al despachar, US5 corrección del despacho).
- **Tipo**: `[TEST]`, `[CODE]`, `[MIGRATION]`, `[SEED]` o `[DOC]`.
- «**Modifica (NNN)**» marca un archivo existente de la feature NNN.
- Abreviaturas de ruta: `cart/`, `order/`, `mail/`, `audit/` = `src/main/java/com/mangateca/api/{cart,order,mail,audit}/`;
  `tcart/`, `torder/`, `taudit/`, `tmail/`, `tpersistence/`, `tseed/` =
  `src/test/java/com/mangateca/api/{cart,order,audit,mail,persistence,platform/seed}/`; `res/` = `src/main/resources/`.

---

## Phase 1: Setup (configuración y migración V19)

**Purpose**: política de envío configurable y esquema.

- [X] T001 [P] [TEST] `ShippingPropertiesTests` con `ApplicationContextRunner`: defaults `flatRate=3990`,
  `freeThreshold=50000`; `flat-rate=0` y `flat-rate=100000` arrancan; `flat-rate=-1`, `flat-rate=100001`,
  `free-threshold=0` y `free-threshold=-5` impiden arrancar (`BindValidationException` en la causa); valores con
  decimales rechazados — `tcart/config/ShippingPropertiesTests.java` — FR-001, Assumptions, quickstart §14
- [X] T002 [CODE] `ShippingProperties` (`@ConfigurationProperties("mangateca.shipping")`, `@Validated`, `record`):
  `flatRate` `BigDecimal` «0 ≤ x ≤ 100.000» (`@NotNull @DecimalMin("0") @DecimalMax("100000") @Digits(integer = 6, fraction = 0)`),
  `freeThreshold` `BigDecimal` «x > 0» (`@NotNull @Positive @Digits(integer = 12, fraction = 0)`); registrar con
  `@EnableConfigurationProperties` en la configuración de `cart`; en `res/application.yaml`
  `mangateca.shipping.flat-rate: ${MANGATECA_SHIPPING_FLAT_RATE:3990}` y
  `free-threshold: ${MANGATECA_SHIPPING_FREE_THRESHOLD:50000}` — `cart/config/ShippingProperties.java`,
  `cart/config/package-info.java` (si aplica), `res/application.yaml` — FR-001, R2
- [X] T003 [TEST] `OrderShippingMigrationIT` (estilo de `PaymentGatewayMigrationIT`): `orders.shipping_cost` existe
  `NUMERIC(12,0) NOT NULL DEFAULT 0`; una fila previa queda con `shipping_cost = 0` y `products_subtotal = total`;
  `products_subtotal` no admite escritura directa; `CHECK (shipping_cost >= 0 AND shipping_cost < total)` rechaza
  negativo y `shipping_cost = total`; `orders_shipment_ck` rechaza despacho parcial (1 o 2 de las 3 columnas), despacho
  en `PAID`, carrier fuera de la lista y guía `"ab"`/`"a b c d"`, y acepta las tres nulas en `SHIPPED`;
  `shipment_corrections`: `UNIQUE (order_id, sequence)`, anterior parcial rechazado, anterior igual al nuevo
  rechazado; `admin_audit_entries` acepta `ORDER_SHIPMENT` con valor anterior nulo; **Modifica (001)**
  `FlywayMigrationIT` con la tabla nueva — `tpersistence/OrderShippingMigrationIT.java`,
  `tpersistence/FlywayMigrationIT.java` — data-model §2, §3, §5, §6
- [X] T004 [MIGRATION] `V19__order_shipping.sql` según data-model: en `orders`,
  `shipping_cost NUMERIC(12,0) NOT NULL DEFAULT 0` con `CHECK (shipping_cost >= 0 AND shipping_cost < total)`,
  `products_subtotal NUMERIC(12,0) GENERATED ALWAYS AS (total - shipping_cost) STORED`,
  `shipment_carrier VARCHAR(20) NULL`, `shipment_tracking_number VARCHAR(40) NULL`, `shipped_at TIMESTAMPTZ NULL` y
  `CONSTRAINT orders_shipment_ck` (las tres nulas, o las tres presentes con `status IN ('SHIPPED','DELIVERED')`,
  `shipment_carrier IN ('CHILEXPRESS','STARKEN','CORREOS_CHILE','BLUE_EXPRESS')` y
  `shipment_tracking_number ~ '^[A-Za-z0-9-]{4,40}$'`); tabla `shipment_corrections` (`id UUID PK`,
  `order_id UUID NOT NULL REFERENCES orders(id)` con índice, `sequence INTEGER NOT NULL`,
  `UNIQUE (order_id, sequence)`, `admin_id UUID NOT NULL`, `admin_email VARCHAR(<AdminActor.MAX_EMAIL_LENGTH>) NOT NULL`,
  `previous_carrier VARCHAR(20) NULL`, `previous_tracking_number VARCHAR(40) NULL`, `carrier VARCHAR(20) NOT NULL`,
  `tracking_number VARCHAR(40) NOT NULL`, `corrected_at TIMESTAMPTZ NOT NULL`, CHECK de lista de carriers y patrón de
  guía, `CHECK ((previous_carrier IS NULL) = (previous_tracking_number IS NULL))`,
  `CHECK ((previous_carrier, previous_tracking_number) IS DISTINCT FROM (carrier, tracking_number))`); en
  `admin_audit_entries`, `DROP`/`ADD` de los CHECK de `change_type` (+ `ORDER_SHIPMENT`), de valor anterior nulo
  (permitido también para `ORDER_SHIPMENT`) y de tipo de recurso (`ORDER_SHIPMENT` → `ORDER`), copiando los nombres y la
  lista vigente de la última migración que los definió — `res/db/migration/V19__order_shipping.sql` — FR-003, FR-006,
  FR-012, FR-023, FR-027, R3, R5, R8, R10

**Checkpoint**: T001 y T003 en verde; `SchemaDriftIT` en verde tras T010 (entidades alineadas con V19).

---

## Phase 2: Foundational (política, transportistas, guía, dependencias)

**Purpose**: piezas que comparten todas las historias.

**⚠️ Frontera de compilación**: T010 cambia la firma de `Order.place` y `Order.ship`; `main` no compila hasta cerrar
T014 (US1) y T021 (US2), y `src/test` (`OrderTests`, `OrderPaymentTests`, `OrderTestData`, `AdminOrderControllerTests`)
hasta T016 y T024. Phase 2, US1 y US2 van en el mismo commit; los unitarios de esta fase se escriben primero y se
ejecutan al cerrar T024.

- [X] T005 [P] [TEST] `ShippingPolicyTests` (sin Spring): subtotal 0 → envío 0, total 0, falta = umbral; subtotal
  49.999 → envío 3.990, total 53.989, falta 1; subtotal 50.000 (umbral inclusivo) y 80.000 → envío 0, falta 0; tarifa
  0 → envío 0 con cualquier subtotal; subtotal negativo → `IllegalArgumentException`; resultados con escala 0 —
  `tcart/ShippingPolicyTests.java` — FR-001, FR-002, edge cases «umbral», «tarifa 0», data-model §1
- [X] T006 [P] [CODE] `ShippingPolicy` (clase `@Component` pública del paquete raíz de `cart`, construida con
  `ShippingProperties`) con `quote(BigDecimal productsSubtotal)` según la tabla de data-model §1, y `record ShippingQuote(BigDecimal productsSubtotal, BigDecimal shippingCost, BigDecimal payableTotal, BigDecimal missingForFreeShipping)`;
  **Modifica (007)** `order/package-info.java`: añadir `"mail"` a `allowedDependencies` — `cart/ShippingPolicy.java`,
  `cart/ShippingQuote.java`, `order/package-info.java` — FR-001, R1, R2, R9
- [X] T007 [P] [TEST] `TrackingNumberTests` (recorta `" 99123456789 "`; acepta 4 y 40 caracteres y `AB-12`; rechaza
  vacío, solo espacios, 3 y 41 caracteres, `"99 12"`, `"99/12"`, `"<b>1234"` con `IllegalArgumentException`) y
  `CarrierTests` (solo `trackingUrl`: para cada uno de los 4 transportistas, la guía aparece en la plantilla de
  research R6 sin codificar y el resultado es una URI `https` válida; sin aserciones de `displayName`) — `torder/domain/TrackingNumberTests.java`,
  `torder/domain/CarrierTests.java` — FR-010, FR-011, edge cases «guía con espacios», «caracteres no admitidos»
- [X] T008 [P] [CODE] `record TrackingNumber(String value)` (constructor compacto: recorta; vacío, < 4, > 40 o fuera de
  `^[A-Za-z0-9-]{4,40}$` → `IllegalArgumentException`; constante `PATTERN` reutilizada por las validaciones web) y
  `enum Carrier { CHILEXPRESS, STARKEN, CORREOS_CHILE, BLUE_EXPRESS }` con `displayName()` y
  `trackingUrl(TrackingNumber)` sobre las plantillas de research R6 (**verificar cada plantilla contra el sitio
  público del transportista** antes de cerrar la tarea; anotar la verificación en el Javadoc) —
  `order/domain/TrackingNumber.java`, `order/domain/Carrier.java` — FR-010, FR-011, R6
- [X] T009 [TEST] `OrderShippingTests` (sin Spring, reloj fijo): `Order.place` con envío 3.990 → `total` = Σ líneas +
  3.990 y `shippingCost` 3.990; envío 0 → `total` = Σ líneas; envío negativo → `IllegalArgumentException`;
  `ship` desde `PAID` guarda `Shipment` (carrier, guía, `shippedAt = now`) y el cambio de estado; `ship` con
  `Shipment` nulo → `IllegalArgumentException` sin cambios; `ship` desde `PENDING_PAYMENT`, `SHIPPED`, `DELIVERED`,
  `CANCELLED` → `OrderTransitionException` sin despacho; `deliver` conserva el `Shipment`; `correctShipment` en
  `SHIPPED` con valores distintos → `true`, datos nuevos, `shippedAt` original, una `ShipmentCorrection` con
  `sequence` 1 y valores anteriores/nuevos; segunda corrección → `sequence` 2; valores iguales → `false` sin
  corrección; orden `SHIPPED` sin despacho previo → anteriores nulos y `shippedAt` = `changedAt` del cambio a
  `SHIPPED` del historial; en `PAID`/`DELIVERED`/`CANCELLED`/`PENDING_PAYMENT` → `OrderTransitionException` sin
  cambios — `torder/domain/OrderShippingTests.java` — FR-003, FR-012, FR-014, FR-022, FR-023, FR-025, data-model §2
- [X] T010 [CODE] Dominio: `@Embeddable Shipment` (`@Getter`, columnas `shipment_carrier` `@Enumerated(STRING)`,
  `shipment_tracking_number`, `shipped_at`; fábrica `Shipment.of(Carrier, TrackingNumber, Instant)`;
  `trackingUrl()` delega en `carrier.trackingUrl`); entidad inmutable `ShipmentCorrection` (`@Getter`, sin setters,
  fábrica package-private, tabla `shipment_corrections`); **Modifica (007/008)** `Order`: campos `shippingCost`
  (`NUMERIC(12,0)`), `productsSubtotal` (`insertable = false, updatable = false`), `@Nullable @Embedded shipment`,
  `@OneToMany(mappedBy, LAZY, cascade = PERSIST) @OrderBy("sequence") shipmentCorrections`;
  `place(..., lines, BigDecimal shippingCost, Instant now)` (envío ≥ 0, `total = Σ subtotales + shippingCost`);
  `ship(AdminActor by, Shipment shipment, @Nullable StatusNote note, Instant now)` (exige `shipment` no nulo; guarda
  despacho y cambio de estado en la misma operación); `correctShipment(AdminActor by, Carrier carrier, TrackingNumber tracking, Instant now) → boolean`
  según data-model §2; getters `shipment()` y `shipmentCorrections()` — `order/domain/Shipment.java`,
  `order/domain/ShipmentCorrection.java`, `order/domain/Order.java` — FR-003, FR-012, FR-014, FR-022, FR-023, FR-025,
  R3, R5, R8

**Checkpoint**: T005 y T007 en verde; T009 en verde al cerrar T024.

---

## Phase 3: User Story 1 - Pagar el envío con la orden (Priority: P1) 🎯 MVP

**Goal**: el carrito muestra el envío, la orden lo congela y el total con envío es lo que se cobra y reembolsa.

**Independent Test**: crear una orden desde un carrito, comprobar subtotal, envío y total; pagarla y comprobar el monto
cobrado; cancelarla pagada y comprobar el reembolso por el total.

- [X] T011 [US1] [TEST] `OrderShippingCostIT`: US1-1 carrito < 50.000 (`shippingCost` 3990, `total` =
  `productsSubtotal` + 3990, `missingForFreeShipping` > 0); US1-2 carrito vacío y carrito con todas las líneas no
  disponibles (envío 0, total 0) y carrito mixto (la línea no disponible no cuenta para el umbral); US1-3 `POST /orders`
  con `expectedTotal` = `total` del carrito → 201 con `productsSubtotal`, `shippingCost`, `total` = suma, y la fila en
  BD coincide; `expectedTotal` igual solo a productos → 409 `order-total-changed`; US1-4 carrito ≥ 50.000 (incluido
  exactamente 50.000) → envío 0 en carrito y orden; US1-5 pagar la orden: `ChargeRequest.amount` (spy de
  `PaymentGateway`) = total con envío; US1-6 cancelación admin desde `PAID` y aprobación tardía sobre orden expirada:
  `refunds.amount` = total con envío; US1-7 orden insertada con `OrderTestData` y `shipping_cost` 2500 mientras la tarifa
  configurada es 3990 → detalle y listados devuelven `shippingCost` 2500 (el costo se lee guardado, no se recalcula;
  sin mocks de `ShippingPolicy`, constitución VI); US1-8 orden insertada sin `shipping_cost` (estilo semilla V4) → `shippingCost` 0, `productsSubtotal` = `total`;
  listados de cliente y admin incluyen los tres montos — `torder/OrderShippingCostIT.java` — US1-1…8, FR-002…FR-007,
  SC-001, SC-002, SC-007, edge cases «tarifa cambia», «líneas no disponibles»
- [X] T012 [US1] [CODE] **Modifica (006)** carrito: `CartSummary` sustituye `total` por `productsSubtotal`,
  `shippingCost`, `payableTotal`, `missingForFreeShipping` (calculados con `ShippingPolicy.quote` sobre las líneas
  `AVAILABLE`); `CartQueryService` inyecta `ShippingPolicy`; `CartResponse` expone `productsSubtotal`, `shippingCost`,
  `total` (= `payableTotal`, descripción «Desde 1.1.0 incluye el envío») y `missingForFreeShipping`; `CartMapper` los
  mapea. Revisar los demás usos de `CartSummary.total()` en `cart` — `cart/application/CartSummary.java`,
  `cart/application/CartQueryService.java`, `cart/web/CartResponse.java`, `cart/web/CartMapper.java` — FR-002, R1
- [X] T013 [US1] [CODE] **Modifica (007)** checkout: `OrderCheckoutService.place` calcula el subtotal con precios
  vigentes, aplica `ShippingPolicy.quote`, compara `payableTotal` con `expectedTotal` (409 `order-total-changed` si
  difieren) y llama a `Order.place(..., shippingCost, now)`; descripción de `PlaceOrderRequest.expectedTotal` (productos
  + envío) — `order/application/OrderCheckoutService.java`, `order/web/PlaceOrderRequest.java` — FR-003, FR-004, R4
- [X] T014 [US1] [CODE] Vistas de dinero: `OrderSummary` y `OrderDetail` + `productsSubtotal`, `shippingCost`;
  `OrderSummaryResponse`, `AdminOrderSummaryResponse`, `OrderDetailResponse`, `AdminOrderDetailResponse` +
  `productsSubtotal`, `shippingCost` (`total` con descripción «productsSubtotal + shippingCost; monto cobrado y
  reembolsado»); `OrderMapper` los mapea; `OrderQueryService` sin consultas nuevas (misma fila, R13) —
  `order/application/OrderSummary.java`, `order/application/OrderDetail.java`, `order/web/OrderSummaryResponse.java`,
  `order/web/AdminOrderSummaryResponse.java`, `order/web/OrderDetailResponse.java`,
  `order/web/AdminOrderDetailResponse.java`, `order/web/OrderMapper.java` — FR-007, R13
- [X] T015 [US1] [TEST] **Modifica (008)** `SalesReportIT`: una orden con envío en el periodo → el monto vendido y el
  ticket promedio suman solo productos; luego **[CODE]** `OrderReportRepository.salesByBucketNative` suma
  `o.products_subtotal` en lugar de `o.total` — `torder/SalesReportIT.java`, `order/domain/OrderReportRepository.java`
  — FR-008, R11, edge case «reporte de ventas»
- [X] T016 [US1] [TEST] Ajustar (no duplicar) los tests que leen `total` del carrito o crean órdenes:
  `CartSummaryTests`, `CartControllerTests`, `CartViewIT`, `CartAddIT`, `CartModifyIT`, `OrderClient`
  (`expectedTotal` = `total` del carrito con envío), `OrderTestData` (columna `shipping_cost` explícita opcional),
  `OrderTests`, `OrderPaymentTests` (nueva firma de `place`), `OrderPlaceIT`, `OrderControllerTests`,
  `OrderHistoryIT`, `OrderInventoryIT`, `OrderConcurrencyIT`, `OrderSecurityIT`, `PendingOrdersReportIT`,
  `MailpitDeliveryIT`, `CatalogCacheIT` (solo los que fallen) — `tcart/**`, `torder/**`, `tmail/MailpitDeliveryIT.java`,
  `src/test/java/com/mangateca/api/catalog/CatalogCacheIT.java` — plan «Project Structure»

**Checkpoint**: T011, T015 y los tests de T016 en verde (tras US2 por la frontera de compilación). US1 entregable con US2.

---

## Phase 4: User Story 2 - Despachar una orden con transportista y guía (Priority: P1)

**Goal**: `PAID → SHIPPED` exige transportista y guía y los guarda con la fecha de despacho.

**Independent Test**: despachar una orden pagada con datos válidos y ver el despacho en el detalle admin; repetir sin
guía y comprobar el rechazo sin cambios.

- [X] T017 [US2] [TEST] `OrderShipmentIT` (parte US2): US2-1 `PUT …/status` `{status: SHIPPED, carrier: CHILEXPRESS, trackingNumber: " 99123456789 ", note: "Caja 2 de 2"}`
  → 200, `shipment.trackingNumber = "99123456789"`, `shippedAt` = reloj, nota guardada; la fila en BD tiene las 3
  columnas; US2-2 sin `carrier` y sin `trackingNumber` → 400 con el campo, orden `PAID` sin despacho; US2-3 `carrier:
  "DHL"` y guía `"ab"` → 400; US2-4 `SHIPPED` sobre `PENDING_PAYMENT`, `SHIPPED`, `DELIVERED`, `CANCELLED` → 409
  `order-status-conflict` sin despacho; orden inexistente con cuerpo inválido → 400 y con cuerpo válido → 404 (FR-013);
  `DELIVERED`/`CANCELLED` con `carrier` o `trackingNumber` → 400; US2-5 `DELIVERED` conserva el despacho; auditoría:
  `ORDER_STATUS` y `ORDER_SHIPMENT` (anterior nulo, nuevo `"CHILEXPRESS 99123456789"`, autor, orden); edge
  «despachos concurrentes»: dos hilos con `CountDownLatch` → un 200 y un 409 — `torder/OrderShipmentIT.java` —
  US2-1…5, FR-009…FR-014, FR-027, SC-004
- [X] T018 [US2] [CODE] **Modifica (008)** web: `AdminOrderStatusRequest` + `carrier` (`String`,
  `@Pattern("CHILEXPRESS|STARKEN|CORREOS_CHILE|BLUE_EXPRESS")`) y `trackingNumber` (`String`, recortado en el constructor
  compacto, `@Pattern(TrackingNumber.PATTERN)`); `ValidAdminStatusChangeValidator` exige ambos con `SHIPPED` y los
  rechaza con `DELIVERED`/`CANCELLED` (violación en el campo); Javadoc/`@Schema` según contracts/shipping.yaml —
  `order/web/AdminOrderStatusRequest.java`, `order/web/ValidAdminStatusChangeValidator.java` — FR-009, FR-011, FR-013, R7
- [X] T019 [US2] [CODE] Comando: `record ShipmentData(Carrier carrier, TrackingNumber trackingNumber)`;
  `AdminStatusChangeCommand.Advance` + `@Nullable ShipmentData shipment` (no nulo si `target == SHIPPED`, nulo en otro
  caso; `IllegalArgumentException` en el constructor compacto); `AdminOrderController` construye `ShipmentData` desde
  la petición — `order/application/ShipmentData.java`, `order/application/AdminStatusChangeCommand.java`,
  `order/web/AdminOrderController.java` — FR-009, R7
- [X] T020 [P] [US2] [CODE] Auditoría: evento público `record OrderShipmentRecorded(UUID orderId, @Nullable String previous, String current, UUID changedBy, String changedByEmail, Instant occurredAt)`
  (valores `"<CARRIER> <guía>"`, ≤ 61 caracteres); **Modifica (019)** `AuditChangeType.ORDER_SHIPMENT(AuditResourceType.ORDER)`;
  `AdminAuditRecorder.on(OrderShipmentRecorded)` (mismo patrón que `on(OrderStatusChangedByAdmin)`) —
  `order/OrderShipmentRecorded.java`, `audit/domain/AuditChangeType.java`, `audit/application/AdminAuditRecorder.java`
  — FR-027, R10
- [X] T021 [US2] [CODE] **Modifica (008)** `AdminOrderService.advance`: con `SHIPPED`, bloquea la orden
  (`findForUpdate`), construye `Shipment.of(carrier, tracking, now)` y llama a `Order.ship`; publica
  `OrderStatusChangedByAdmin` y `OrderShipmentRecorded` (anterior nulo); `DELIVERED` sin cambios —
  `order/application/AdminOrderService.java` — FR-012, FR-014, FR-027
- [X] T022 [US2] [CODE] Vista del despacho: `OrderDetail` + `ShipmentView(Carrier carrier, String carrierName, String trackingNumber, Instant shippedAt, String trackingUrl)`
  nulable; `ShipmentResponse` (campos de contracts/shipping.yaml); `OrderDetailResponse` y `AdminOrderDetailResponse` +
  `shipment` nulable; `OrderMapper` — `order/application/OrderDetail.java`, `order/web/ShipmentResponse.java`,
  `order/web/OrderDetailResponse.java`, `order/web/AdminOrderDetailResponse.java`, `order/web/OrderMapper.java` —
  FR-015, FR-016
- [X] T023 [US2] [TEST] **Modifica (008)** `AdminOrderControllerTests`: `SHIPPED` sin `carrier`/`trackingNumber` → 400,
  con ellos → comando con `ShipmentData`; `DELIVERED` con `carrier` → 400 — `torder/web/AdminOrderControllerTests.java`
  — FR-009, FR-013
- [X] T024 [US2] [TEST] Ajustar los tests que despachan por HTTP o leen órdenes `SHIPPED`: `AdminOrderIT`,
  `AdminOrderConcurrencyIT`, `AdminOrderTraceIT`, `AdminOrderCancelIT`, `AdminOrderSearchIT`, `OrderStatusChangedByAdminTests`,
  **Modifica (019)** `AdminAuditActivityIT` (despacho con `carrier`/`trackingNumber`; nota «Retira Starken» se mantiene)
  y `AdminAuditAtomicityIT`; `OrderClient` con un helper `adminShip(order, carrier, trackingNumber)` — `torder/**`,
  `taudit/AdminAuditActivityIT.java`, `taudit/AdminAuditAtomicityIT.java`, `torder/support/OrderClient.java` — plan
  «Project Structure»

**Checkpoint**: `./mvnw verify` compila; T009, T011, T017, T023, T024 en verde; `SchemaDriftIT` y `ModularityTests` en
verde. Antes del commit, regenerar el contrato con `./mvnw test -Dtest=OpenApiContractIT -Dmangateca.openapi.update=true`
(los DTO de carrito, orden y estado cambiaron) para que `OpenApiContractIT` y `PublicContractTests` sigan en verde;
T040 completa después anotaciones, ejemplos y guía. **Commit 1**.

---

## Phase 5: User Story 3 - El cliente sigue su envío (Priority: P1)

**Goal**: el dueño ve transportista, guía, fecha y enlace; nadie más ve la orden.

**Independent Test**: consultar una orden enviada como su dueño (datos y enlace) y como otro cliente (404).

- [X] T025 [US3] [TEST] `OrderShipmentIT` (parte US3): US3-1 dueño de una orden `SHIPPED` → `shipment` con `carrier`,
  `carrierName`, `trackingNumber`, `shippedAt`, `trackingUrl` que contiene la guía; idem `DELIVERED`; US3-2 orden
  `PAID` y `PENDING_PAYMENT` → `shipment` ausente/nulo, con `shippingCost` y `total`; US3-3 orden `SHIPPED` y
  `DELIVERED` insertadas sin despacho (`OrderTestData`) → 200 sin `shipment` para cliente y admin; el detalle del
  cliente no expone `shipmentCorrections` — `torder/OrderShipmentIT.java` — US3-1…3, FR-015, FR-016, SC-005
- [X] T026 [P] [US3] [TEST] `OrderShipmentSecurityIT`: US3-4 otro cliente consulta una orden ajena enviada → 404 igual
  al de una orden inexistente (mismo `ProblemDetail`) y sin datos de despacho en el cuerpo; `PUT …/status` con
  `SHIPPED` y `PUT …/shipment` como `CUSTOMER` → 403 y sin token → 401, sin cambios en BD —
  `torder/OrderShipmentSecurityIT.java` — US3-4, FR-017, FR-026
- [X] T027 [US3] [CODE] Completar lo que falle de T025/T026 en `OrderQueryService`/`OrderMapper` (el detalle del
  cliente no carga `shipmentCorrections`; filtro por `sub` existente) — `order/application/OrderQueryService.java`,
  `order/web/OrderMapper.java` — FR-016, FR-017, R13

**Checkpoint**: T025 y T026 en verde.

---

## Phase 6: User Story 4 - Aviso por correo al despachar (Priority: P2)

**Goal**: un despacho exitoso envía un único correo tras el commit; un fallo de correo no afecta al despacho.

**Independent Test**: despachar y ver un correo con transportista, guía y enlace; con SMTP caído, la orden queda enviada.

- [X] T028 [P] [US4] [TEST] `ShipmentEmailsTests` (sin Spring): destinatario `customerEmail`; asunto
  `Tu pedido de Mangateca va en camino`; texto con ID de la orden, `carrierName`, guía y `trackingUrl` según
  contracts/emails.md; HTML con `<a href="{trackingUrl}">Seguir mi envío</a>` y valores escapados; tipo
  `EmailType.ORDER_SHIPPED` — `torder/application/ShipmentEmailsTests.java` — FR-018, contracts/emails.md
- [X] T029 [P] [US4] [CODE] **Modifica (012)** `EmailType` + `ORDER_SHIPPED` (etiqueta de métrica `order_shipped`);
  `ShipmentEmails` (`@Component` de `order.application`, patrón de `RecoveryEmails`) arma el `OutgoingEmail` —
  `mail/EmailType.java`, `order/application/ShipmentEmails.java` — FR-018, FR-020, R9
- [X] T030 [US4] [TEST] `OrderShipmentIT` (parte US4): US4-1 despacho → exactamente 1 correo a `customer_email` con ID,
  transportista, guía y enlace (SMTP de prueba); US4-2 despachos 400 y 409 → 0 correos; despacho revertido (`@MockitoSpyBean OrderRepository`
  que lanza al guardar tras `Order.ship`; frontera de I/O, constitución VI) → 0 correos y orden `PAID`; US4-3 SMTP caído
  (patrón de los IT de la 012) → 200, orden `SHIPPED` con despacho, métrica `mangateca.mail.failures{type=order_shipped}`
  = 1 y log sin destinatario ni asunto; US4-4 `DELIVERED` → 0 correos; despachos concurrentes → 1 correo —
  `torder/OrderShipmentIT.java` — US4-1…4, FR-018…FR-021, SC-006
- [X] T031 [US4] [CODE] `AdminOrderService.advance` (a `SHIPPED`) llama a `EmailSender.send(shipmentEmails.shipped(order))`
  dentro de la transacción, después de `Order.ship` — `order/application/AdminOrderService.java` — FR-018, FR-019, R9

**Checkpoint**: T028 y T030 en verde; `ModularityTests` en verde con `order → mail`.

---

## Phase 7: User Story 5 - Corregir los datos del despacho (Priority: P3)

**Goal**: el administrador corrige transportista o guía de una orden enviada, con historial, auditoría y correo.

**Independent Test**: corregir la guía y ver el dato nuevo, la corrección registrada y un correo; sobre una entregada, 409.

- [X] T032 [US5] [TEST] `ShipmentCorrectionIT`: US5-1 `PUT …/shipment` con otra guía → 200, `shipment` nuevo,
  `shippedAt` original, `shipmentCorrections` con 1 entrada (admin, `correctedAt`, anteriores y nuevos), costo de envío
  intacto; auditoría `ORDER_SHIPMENT` con anterior y nuevo; dos correcciones → orden más antigua primero; US5-2 1 correo
  con los datos corregidos; US5-3 mismos valores (incluida la guía con espacios alrededor) → 200 sin corrección, sin
  auditoría ni correo; US5-4 sobre `DELIVERED`, `CANCELLED`, `PAID`, `PENDING_PAYMENT` → 409 `order-status-conflict`
  sin cambios; cuerpo inválido (sin `carrier`, guía `"ab"`) → 400; orden inexistente → 404; orden `SHIPPED` sin
  despacho previo → 200 con anteriores nulos y `shippedAt` del historial — `torder/ShipmentCorrectionIT.java` —
  US5-1…4, FR-022…FR-025, FR-027
- [X] T033 [US5] [CODE] Web: `record ShipmentCorrectionRequest(@NotNull @Pattern(...) String carrier, @NotBlank @Pattern(TrackingNumber.PATTERN) String trackingNumber)`
  (recorta en el constructor compacto); `ShipmentCorrectionResponse` (campos de contracts/shipping.yaml);
  `AdminOrderController` `PUT /api/v1/admin/orders/{orderId}/shipment` con `@PreAuthorize("hasRole('ADMIN')")`, autor
  del token, 200 `AdminOrderDetailResponse` — `order/web/ShipmentCorrectionRequest.java`,
  `order/web/ShipmentCorrectionResponse.java`, `order/web/AdminOrderController.java` — FR-022, FR-026, R8
- [X] T034 [US5] [CODE] `record CorrectShipmentCommand(UUID orderId, Carrier carrier, TrackingNumber trackingNumber, AdminActor by)`;
  `AdminOrderService.correctShipment` (`@PreAuthorize("hasRole('ADMIN')")`, `@Transactional`): 404 si no existe,
  `findForUpdate`, `Order.correctShipment`; si devolvió `true`, publica `OrderShipmentRecorded` (anterior
  `"<CARRIER> <guía>"` o nulo) y envía el correo `ORDER_SHIPPED`; `OrderTransitionException` → 409
  `order-status-conflict` — `order/application/CorrectShipmentCommand.java`, `order/application/AdminOrderService.java`
  — FR-022…FR-025, FR-027, R8
- [X] T035 [US5] [CODE] Detalle admin con historial: `OrderDetail` + `List<CorrectionView>` (solo en la consulta admin,
  una consulta extra por `shipmentCorrections`); `AdminOrderDetailResponse.shipmentCorrections` (vacía si no hay);
  `OrderMapper` — `order/application/OrderDetail.java`, `order/application/OrderQueryService.java`,
  `order/web/AdminOrderDetailResponse.java`, `order/web/OrderMapper.java` — FR-023, R13
- [X] T036 [US5] [TEST] `OrderShipmentSecurityIT` (parte US5): `PUT …/shipment` como `CUSTOMER` → 403, sin token →
  401, sin cambios; **Modifica** `AdminOrderControllerTests` con la validación del cuerpo de corrección —
  `torder/OrderShipmentSecurityIT.java`, `torder/web/AdminOrderControllerTests.java` — FR-026

**Checkpoint**: T032 y T036 en verde; regenerar el contrato como en el checkpoint de US2 (operación nueva
`adminCorrectOrderShipment`). **Commit 2**.

---

## Phase 8: Datos semilla (feature 011)

**Purpose**: la semilla muestra cada escenario de FR-028.

- [X] T037 [SEED] `V11__order_shipping.sql` con IDs según `docs/seed-data.md` y números de orden siguientes al último
  usado: órdenes con `shipping_cost` 3990 en `PENDING_PAYMENT`, `PAID`, `SHIPPED`, `DELIVERED` y `CANCELLED` (desde
  `PAID`, con `Refund` por el `total` con envío); una con envío gratis (subtotal ≥ 50.000, `shipping_cost` 0); una
  `SHIPPED` con despacho por cada transportista (4); una `DELIVERED` con despacho; una `SHIPPED` con una fila en
  `shipment_corrections` y sus dos entradas de auditoría `ORDER_SHIPMENT` (despacho con anterior nulo y corrección);
  `CREATE OR REPLACE` de `seed.assert_invariants()` conservando las comprobaciones vigentes y añadiendo: `total =
  products_subtotal + shipping_cost`, despacho solo en `SHIPPED`/`DELIVERED`, correcciones solo en órdenes con
  despacho y la última corrección igual al despacho vigente. Las órdenes de V4/V10 cubren las «antiguas» (envío 0, sin
  despacho) — `res/db/seed/V11__order_shipping.sql` — FR-028, R14, plan «Escenarios semilla»
- [X] T038 [TEST] **Modifica (011)** `SeedDataIT`: cada escenario de FR-028 (un ejemplo por estado con envío, envío
  gratis, 4 transportistas, entregada con despacho, corrección con su auditoría, reembolso con envío, orden V4 con envío
  0 y sin despacho) e invariantes; ajustar sus despachos por HTTP con `carrier`/`trackingNumber` —
  `tseed/SeedDataIT.java` — FR-028, SC-008
- [X] T039 [P] [DOC] **Modifica (011)** sección «Envío y seguimiento»: IDs, cuentas, qué muestra cada orden y la
  configuración por defecto de la tarifa y el umbral — `docs/seed-data.md` — FR-028

**Checkpoint**: T038 en verde; `ApiExamplesSeedIT` y `WalkthroughsIT` en verde.

---

## Phase 9: Polish & Cross-Cutting (contrato, documentación, carga, validación)

- [X] T040 [DOC] Anotaciones OpenAPI de `getMyCart`, `placeOrder`, `getMyOrder`, `adminChangeOrderStatus` (ejemplos
  `ship` y `shipWithoutTracking`) y `adminCorrectOrderShipment` (200/400/401/403/404/409) según
  [contracts/shipping.yaml](contracts/shipping.yaml); ejemplos en `res/openapi/examples/cart.json` y `orders.json`;
  sección de envío, despacho y cambio de significado de `total` en `res/openapi/guide.md`; recorridos en
  `res/openapi/walkthroughs.json`; regenerar con `./mvnw test -Dtest=OpenApiContractIT -Dmangateca.openapi.update=true`
  y `docs/api/`. No editar `docs/api/published/1.0.0/` — controladores de T018, T033, `CartController`,
  `OrderController`, `res/openapi/`, `docs/api/` — FR-029, DoD
- [X] T041 [DOC] **Modifica (028)** `docs/api/acknowledgements/1.1.0.md`: añadir una línea por cada incompatible
  que `PublicContractTests`/`Changelog.evaluate` detecten en el contrato público, y ninguna más (si no detectan
  ninguno de la 029, el archivo no cambia). `carrier`/`trackingNumber` obligatorios en
  `PUT /api/v1/admin/orders/{orderId}/status` (operación admin, fuera del contrato público de la 026) y el cambio de
  significado de `total` del carrito y de la orden se documentan en las descripciones de campo y operación, en
  `res/openapi/guide.md` y en el registro de cambios (FR-029, R12) — `docs/api/acknowledgements/1.1.0.md`
  — FR-029, R12
- [X] T042 [P] [CODE] **Modifica** `CatalogAndPurchaseSimulation`: `expectedTotal` = `total` del carrito con envío —
  `src/test/java/com/mangateca/api/loadtest/CatalogAndPurchaseSimulation.java` — plan «Project Structure»
- [X] T043 Validación final: `./mvnw verify` sin advertencias; quickstart §1–§14 en local con perfil `dev` (incluye el
  correo en el SMTP local y el arranque fallido con `MANGATECA_SHIPPING_FREE_THRESHOLD=0`) —
  `specs/029-order-shipping-tracking/quickstart.md` — SC-001…SC-008

---

## Dependencies & Execution Order

- **Phase 1**: T001 (RED) → T002 (GREEN); T003 (RED) → T004 (GREEN).
- **Phase 2** depende de T002 y T004. T005 → T006; T007 → T008; T009 → T010 (T010 depende de T008). `main` compila al
  cerrar T014 y T021; los tests, al cerrar T016 y T024.
- **US1 (Phase 3)** depende de Phase 2. T011 → T012 → T013 → T014; T015 y T016 al final.
- **US2 (Phase 4)** depende de Phase 2 y comparte frontera de compilación con US1 (mismo commit). T017 → T018 → T019 →
  T020/T021 → T022; T023 y T024 al final.
- **US3** depende de US2 (T022). **US4** depende de US2 (T021) y de T006 (`order → mail`). **US5** depende de US2 y de
  US4 (T029, correo de corrección).
- **Semilla (Phase 8)** depende de T004 y de US5 (forma de `shipment_corrections` y auditoría).
- **Phase 9**: T040 tras T033; T041 tras T040; T042 tras US1; T043 al final.

```text
Setup ─▶ Foundational ─▶ US1 + US2 (commit 1) ─┬─▶ US3 ─────────┐
                                               └─▶ US4 ─▶ US5 ──┴─▶ Semilla ─▶ Polish
```

## Parallel Opportunities

- Phase 1: T001/T002 en paralelo con T003/T004.
- Phase 2: T005/T006 y T007/T008 en paralelo entre sí; T009/T010 tras T008.
- US2: T020 (auditoría) en paralelo con T018/T019.
- Tras US2: US3 (T025–T027) en paralelo con T028/T029 de US4 (archivos disjuntos); T026 en paralelo con T025.
- Phase 8–9: T039 y T042 en paralelo con cualquiera.

```text
# Phase 2, unitarios en paralelo
T005 ShippingPolicyTests | T007 TrackingNumberTests + CarrierTests | T001 ShippingPropertiesTests
# Tras US2
T025 OrderShipmentIT (US3) | T026 OrderShipmentSecurityIT | T028 ShipmentEmailsTests + T029 ORDER_SHIPPED
```

## Implementation Strategy

- **MVP**: Phase 1 + Phase 2 + US1 + US2 + US3. Las tres historias son P1 y US1/US2 comparten frontera de compilación;
  US3 es la lectura de lo que US2 escribe.
- Después US4 (correo), US5 (corrección), semilla y Phase 9.
- **Commits sugeridos** (agrupados por fase, Conventional Commits con IDs de tarea):
  1. `feat(order): charge shipping and record carrier and tracking on dispatch (T001-T024)`.
  2. `feat(order): shipment tracking view, shipped email, and shipment corrections (T025-T036)`.
  3. `chore(seed): order shipping seed scenarios and api docs (T037-T043)`.

## Trazabilidad escenarios → tests

| Escenarios | Test |
|-----------|------|
| FR-001, Assumptions (configuración inválida) | T001 `ShippingPropertiesTests` |
| FR-001, FR-002, edge «umbral», «tarifa 0» | T005 `ShippingPolicyTests` |
| FR-010, FR-011, edge «guía» | T007 `TrackingNumberTests`, `CarrierTests` |
| FR-003, FR-012, FR-014, FR-022…FR-025 (dominio) | T009 `OrderShippingTests` |
| US1-1…8, FR-002…FR-007, SC-001, SC-002, SC-003, SC-007 | T011 `OrderShippingCostIT` |
| FR-008, edge «reporte de ventas» | T015 `SalesReportIT` |
| US2-1…5, FR-009…FR-014, FR-027, SC-004, edge «concurrentes» | T017 `OrderShipmentIT` |
| US3-1…3, FR-015, FR-016, SC-005 | T025 `OrderShipmentIT` |
| US3-4, FR-017, FR-026 | T026, T036 `OrderShipmentSecurityIT` |
| US4-1…4, FR-018…FR-021, SC-006 | T028 `ShipmentEmailsTests`, T030 `OrderShipmentIT` |
| US5-1…4, FR-022…FR-025, FR-027 | T032 `ShipmentCorrectionIT` |
| FR-028, SC-008 | T038 `SeedDataIT` + T039 |
| FR-029 | T040, T041 (`OpenApiContractIT`, `PublicContractTests`) |
| Migración V19 | T003 `OrderShippingMigrationIT` |
