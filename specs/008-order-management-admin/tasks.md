---
description: "Task list for 008-order-management-admin"
---

# Tasks: Order Management (admin)

**Input**: Design documents from `/specs/008-order-management-admin/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/orders-admin-delta.yaml](contracts/orders-admin-delta.yaml),
[quickstart.md](quickstart.md)

**Constitución**: v5.0.0

## Reglas de esta lista

- **Tests (Principio VI)**: solo los obligatorios y los que la spec pide explícitamente («cada
  escenario de aceptación de esta sección MUST tener un test automatizado»):
  - Invariantes de dominio de `Order.cancelByAdmin`, `Order.ship/deliver` con autor y nota,
    `StatusNote`, `AdminActor`, `Refund` y el periodo en America/Santiago como tests unitarios sin
    Spring ni BD (VI.2).
  - Seguridad: 401 sin token y 403 con rol CUSTOMER (cuerpo válido e inválido) (VI.3).
  - Flujo feliz de cancelar y de filtrar (VI.4).
  - Un test por cada escenario Given-When-Then de `spec.md` (tabla «Trazabilidad escenarios →
    tests»).
  - Lo que research R14 fija como test: migración V8, concurrencia (`AdminOrderConcurrencyIT`) y
    pasarela caída al reembolsar.
  - Los casos borde de `spec.md` que no son escenarios se implementan en sus tareas; solo tienen
    test propio los que nombra la tabla de trazabilidad.
  - Sin tests de mappers, DTO ni getters. Sin objetivo de cobertura.
- `ModularityTests`, `ApiApplicationTests` y `SchemaDriftIT` **ya existen** y cubren `order` sin
  cambios: no se genera tarea; corren en cada checkpoint.
- **Test-first**: dentro de cada fase, las tareas `[TEST]` van antes que las de implementación que
  cubren y deben fallar (o no compilar) hasta que esa implementación exista.
- **Mocks**: solo `AdminOrderService` en `@WebMvcTest`; en los IT, únicamente `PaymentGateway`
  (`@MockitoBean`) para la pasarela caída. El tiempo se controla con `MutableClock` de la 007 y
  **todo IT que lo importe** llama a `mutableClock.set(Instant.now())` en su `@BeforeEach`.
- **Órdenes de `OrderTestData`**: no descuentan stock. Los escenarios que afirman el stock
  devuelto (cancelables, reembolso, pasarela caída, concurrencia) crean y pagan la orden por HTTP
  (`OrderClient` de la 007). `OrderTestData.order(...)` solo se usa para órdenes no cancelables,
  para fijar `createdAt` en los filtros y para el historial anterior a la feature (FR-014); sus
  productos MUST tener fila en `stock_levels`.
- **Precios en CLP enteros**: P = 1000 y Q = 1000, así 2 × P + 1 × Q = 3000 (escenario de
  reembolso). Stock inicial P = 7 y Q = 4: tras crear la orden queda 5 y 3, como pide el escenario.
- **Datos de prueba** solo en `src/test`: productos y stock con
  `CartTestData.publishedProduct(catalog, inventory, title, price, stock)`, órdenes con
  `OrderTestData` (ampliado en T014). Cada IT llama, al empezar, a `OrderTestData.clear()`,
  `CartTestData.clear()` y `CatalogTestData.clear()` en ese orden. **Ningún `INSERT` de datos en V8.**
- **Tokens**: `TestTokens.token(subject, List.of("ADMIN"), email)` y
  `token(subject, List.of("CUSTOMER"), email)`. Para el «administrador X / Y» se usan dos `subject`
  y dos correos distintos (`x-admin@example.com`, `y-admin@example.com`).
- **`@WebMvcTest`**: el `@Import` existente de `AdminOrderControllerTests` (007), con
  `jwt().jwt(j -> j.subject(<uuid>).claim("email", "admin@example.com")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))`.
- **IT con HTTP**: `@SpringBootTest(webEnvironment = RANDOM_PORT)` +
  `@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class})`
  + `RestTestClient`, como `test/AdminOrderIT.java`.
- **Nombres de la API**: PENDIENTE_PAGO → `PENDING_PAYMENT`, PAGADA → `PAID`, ENVIADA → `SHIPPED`,
  ENTREGADA → `DELIVERED`, CANCELADA → `CANCELLED`; ADMINISTRADOR → `ADMIN`, EXPIRADA →
  `EXPIRED`; LIBERACION → `RELEASE`. Parámetros del listado: estado → `status`, cliente →
  `customer`, desde → `from`, hasta → `to`. Nota → `note`.
- **Archivos que no se modifican** (plan): `SecurityConfiguration`, `GlobalExceptionHandler`,
  `OrderStatus`, `OrderCancellationService`, `OrderPaymentService`, `OrderExpirationService`,
  `InventoryReservations`, V1–V7, `pom.xml` ni los contratos de 003–006.
- **Tests de 001–007 que cambian** (SC-006): `FlywayMigrationIT` (T001), `OrderMigrationIT` (T001),
  `OrderTests` (T005: solo la firma de `ship/deliver`, sin cambiar sus aserciones),
  `AdminOrderControllerTests` (T013, T017). `AdminOrderIT` y `OrderHistoryIT` **no cambian**:
  solo afirman tamaño, `status` y `changedAt` del historial, así que `note` y `adminEmail` no los
  rompen. La fila «status CANCELLED → 400 en `status`» de
  `AdminOrderControllerTests` (T058 de la 007) deja de ser válida por FR-001/FR-017 (CANCELLED
  pasa a ser un destino admitido); es la excepción de SC-006 «lista cerrada de estados destino del
  cambio de estado administrativo» y se reemplaza en T017.
- **Sin PII en logs**: nunca se registran la nota, el correo del cliente ni el del administrador.
- **Fuera de alcance** (spec): reembolsos parciales o reales, cancelar `SHIPPED`/`DELIVERED`,
  notas internas, acciones masivas, exportación, búsqueda por nombre/producto/monto, índices
  especulativos.

## Format: `- [ ] [ID] [P?] [USn?] [Tipo] Descripción — ruta(s) — requisito / escenario`

- **[P]**: no comparte archivos con otra `[P]` de la misma fase y puede ir en paralelo con ellas
  **una vez cumplidas sus dependencias**. **Nunca** en tareas que tocan `V8__order_admin_management.sql`,
  `Order`, `AdminOrderService`, `AdminOrderController`, `AdminOrderStatusRequest` o
  `AdminOrderControllerTests`.
- **[USn]**: historia de `spec.md` (US1–US4).
- **Tipo**: `[TEST]`, `[CODE]`, `[MIGRATION]` o `[DOC]`.
- «**Modifica (007)**» marca un archivo existente de la feature 007 («(001)» de la 001).
- Abreviaturas de ruta: `main/` = `src/main/java/com/mangateca/api/order/`,
  `test/` = `src/test/java/com/mangateca/api/order/`,
  `persistence/` = `src/test/java/com/mangateca/api/persistence/`. Las demás rutas son completas
  desde la raíz del repositorio.

---

## Phase 1: Setup

**Purpose**: ninguno. La feature amplía el módulo `order` de la 007 en sus paquetes existentes
(plan «Structure Decision»): sin módulo, dependencia Maven, ADR ni configuración nuevos.

Sin tareas.

---

## Phase 2: Foundational (bloquea todas las historias)

**Purpose**: esquema V8, dominio ampliado (autor, nota, motivo `ADMIN`, reembolso), puerto de
reembolso, vistas del detalle con nota/autor/reembolso, extracción de claims y el comando de cambio
de estado con autor. Al cerrar la fase, el despacho de la 007 ya registra autor y nota opcional.

**⚠️ CRITICAL**: ninguna historia empieza antes de cerrar esta fase.

### Migración V8 (test-first)

- [X] T001 [TEST] **Modifica (001, 007)**. `FlywayMigrationIT`: la lista de tablas incluye `refunds`. `OrderMigrationIT`: (1) `order_status_changes` tiene `admin_id UUID NULL`, `admin_email VARCHAR(254) NULL`, `note VARCHAR(500) NULL`; (2) `orders_cancellation_reason_ck` y `order_status_changes_cancellation_reason_ck` aceptan `'ADMIN'` y siguen rechazando un valor desconocido; (3) `order_status_changes_admin_ck` «`(admin_id IS NULL) = (admin_email IS NULL)`» rechaza solo uno de los dos; (4) `order_status_changes_note_ck` «`note IS NULL OR (admin_id IS NOT NULL AND char_length(note) BETWEEN 1 AND 500)`» rechaza nota sin administrador, nota vacía y nota de 501 caracteres; (5) `refunds`: `refunds_order_uk` y `refunds_payment_attempt_uk` rechazan un segundo reembolso de la misma orden o del mismo intento, `amount` «`NUMERIC(12,0) NOT NULL CHECK (amount > 0)`» rechaza 0, FK a `payment_attempts(id)` y `ON DELETE CASCADE` desde `orders(id)`; (6) filas de `order_status_changes` anteriores quedan con las tres columnas en `NULL`. Debe fallar hasta T002. — `persistence/FlywayMigrationIT.java`, `persistence/OrderMigrationIT.java` — data-model §7; FR-014; SC-006; research R14
- [X] T002 [MIGRATION] Crear `V8__order_admin_management.sql` exactamente según data-model §7: `DROP` + `ADD` de `orders_cancellation_reason_ck` y `order_status_changes_cancellation_reason_ck` con «`IN ('CUSTOMER', 'EXPIRED', 'ADMIN')`»; columnas `admin_id UUID NULL`, `admin_email VARCHAR(254) NULL`, `note VARCHAR(500) NULL`; `order_status_changes_admin_ck`, `order_status_changes_note_ck`; tabla `refunds` (`id UUID PRIMARY KEY`, `order_id UUID NOT NULL` FK `orders(id) ON DELETE CASCADE` + `refunds_order_uk`, `payment_attempt_id UUID NOT NULL` FK `payment_attempts(id)` + `refunds_payment_attempt_uk`, `amount NUMERIC(12,0) NOT NULL CHECK (amount > 0)`, `gateway_reference VARCHAR(64) NOT NULL`, `refunded_at TIMESTAMPTZ NOT NULL`). Sin índices nuevos en `orders` (research R10). V1–V7 intactas. — `src/main/resources/db/migration/V8__order_admin_management.sql` — data-model §7; research R5, R6, R10; Constitución IV

### Value objects (tests obligatorios VI.2, test-first)

- [X] T003 [P] [TEST] Crear `StatusNoteTests` (recorta con `strip()` los espacios al inicio y al final; `"   "`, `""` y 501 caracteres tras recortar → `IllegalArgumentException`; 1 y 500 caracteres → válidos; `"  Pedido fraudulento  "` → `"Pedido fraudulento"`) y `AdminActorTests` (`id` y `email` obligatorios; `email` en blanco o de más de 254 caracteres → `IllegalArgumentException`). Deben no compilar hasta T004. — `test/domain/StatusNoteTests.java`, `test/domain/AdminActorTests.java` — FR-003; Edge Cases (nota con espacios); data-model §4
- [X] T004 [P] [CODE] Crear los records `StatusNote(String value)` (constructor compacto: `strip()`; vacío o > 500 → `IllegalArgumentException`) y `AdminActor(UUID id, String email)` («ambos obligatorios; `email` no en blanco, ≤ 254»). — `main/domain/StatusNote.java`, `main/domain/AdminActor.java` — FR-003, FR-011; data-model §4; research R6

### Agregado `Order` (tests obligatorios VI.2, test-first)

- [X] T005 [TEST] **Modifica (007)** `OrderTests` y crea `RefundTests`. En `OrderTests`: las llamadas existentes a `ship(now)`/`deliver(now)` pasan a `ship(actor, null, now)`/`deliver(actor, null, now)` sin cambiar sus aserciones; nuevos: (1) `ship`/`deliver` registran un `OrderStatusChange` con `adminId`, `adminEmail` y la nota (o nota `null`); (2) `cancelByAdmin` desde `PENDING_PAYMENT` con `refundReference = null` → `CANCELLED`, `cancellationReason = ADMIN`, `updatedAt = now`, último cambio con actor y nota, `getRefund()` vacío; (3) desde `PENDING_PAYMENT` con `refundReference` no nulo → `IllegalArgumentException` sin cambios; (4) desde `PAID` con referencia → `Refund` por `total` asociado a `approvedPayment()`, con `gatewayReference` y `refundedAt = now`; (5) desde `PAID` sin referencia → `IllegalArgumentException` sin cambios; (6) desde `SHIPPED`, `DELIVERED`, `CANCELLED` → `OrderTransitionException` sin cambios; (7) `cancel(CUSTOMER|EXPIRED)` sigue rechazando `PAID`; (8) los cambios de creación, pago y cancelación del cliente/expiración tienen `adminId`, `adminEmail` y `note` en `null`. `RefundTests`: `amount > 0` e igual al `total`; `gatewayReference` 1–64 caracteres; todos los campos obligatorios. Deben no compilar hasta T006. — `test/domain/OrderTests.java`, `test/domain/RefundTests.java` — FR-001, FR-005, FR-011, FR-014; data-model §1–§3; research R2
- [X] T006 [CODE] **Modifica (007)**. `CancellationReason { CUSTOMER, EXPIRED, ADMIN }`. `OrderStatusChange`: `@Nullable UUID adminId`, `@Nullable String adminEmail` («`String` (≤ 254)»), `@Nullable String note` («`String` (1–500)», solo con `adminId`), nueva fábrica con `AdminActor` y `@Nullable StatusNote`; sigue inmutable. Entidad nueva `Refund` (`@Getter` Lombok; `id`, `order`, `paymentAttempt`, `amount` `BigDecimal` escala 0 «`> 0`; igual al `total`», `gatewayReference` «`String` (1–64)», `refundedAt`; fábrica package-private). `Order`: `@OneToMany(mappedBy = "order", cascade = ALL, fetch = LAZY) List<Refund> refunds` expuesta como `Optional<Refund> getRefund()`; `Optional<PaymentAttempt> approvedPayment()`; `ship(AdminActor by, @Nullable StatusNote note, Instant now)` y `deliver(...)` reemplazan `ship(now)`/`deliver(now)`; `cancelByAdmin(AdminActor by, StatusNote note, @Nullable String refundReference, Instant now)` con las reglas de data-model §1. `OrderStatus.canTransitionTo` **no cambia**. Ajustar la llamada de `AdminOrderService` en T012 (el proyecto compila de nuevo al cerrar T012). — `main/domain/CancellationReason.java`, `main/domain/OrderStatusChange.java`, `main/domain/Refund.java`, `main/domain/Order.java` — FR-001, FR-005, FR-011, FR-014; data-model §1–§3; research R2, R5, R6; Constitución II; depende de T002, T004

### Puerto de pago

- [X] T007 [P] [CODE] **Modifica (007)**. `PaymentGateway` gana `String refund(UUID orderId, String paymentReference, BigDecimal amount)` (devuelve la referencia del reembolso o lanza `PaymentGatewayUnavailableException`); `SimulatedPaymentGateway.refund` aprueba siempre y devuelve `"sim_" + UUID.randomUUID()`. — `main/application/PaymentGateway.java`, `main/payment/SimulatedPaymentGateway.java` — FR-005; research R4; Constitución I, VII

### Vistas de lectura y DTO del detalle (compartidos por US1 y US3)

- [X] T008 [CODE] **Modifica (007)** `OrderDetail`: `StatusChange` + `@Nullable String note`, `@Nullable String adminEmail`; `OrderDetail` + `@Nullable RefundView refund` (`amount`, `gatewayReference`, `paymentGatewayReference`, `refundedAt`), poblado en `OrderDetail.of(order)` desde `order.getRefund()` y su intento de pago. El detalle sigue con 5 consultas fijas (orden, líneas, historial, intentos, reembolso). — `main/application/OrderDetail.java` — FR-012, FR-013; data-model §5; research R5, R13; depende de T006
- [X] T009 [CODE] **Modifica (007)**. `StatusChangeResponse` + `@Nullable String note` (sin autor); nuevo `AdminStatusChangeResponse` (campos de `StatusChangeResponse` + `@Nullable String adminEmail`; sin `adminId`); nuevo `RefundResponse(long amount, String gatewayReference, String paymentGatewayReference, Instant refundedAt)`; `OrderDetailResponse` y `AdminOrderDetailResponse` + `@Nullable RefundResponse refund` (siempre presente en el JSON, `null` si no hay); `AdminOrderDetailResponse.statusHistory` pasa a `List<AdminStatusChangeResponse>`; métodos de mapeo en `OrderMapper`. Records planos según el `allOf` del contrato. — `main/web/StatusChangeResponse.java`, `main/web/AdminStatusChangeResponse.java`, `main/web/RefundResponse.java`, `main/web/OrderDetailResponse.java`, `main/web/AdminOrderDetailResponse.java`, `main/web/OrderMapper.java` — FR-012, FR-013, FR-017; contrato `StatusChangeResponse`, `AdminStatusChangeResponse`, `RefundResponse`; research R13; depende de T008

### Autor del cambio desde el token

- [X] T010 [P] [CODE] Crear `TokenClaims` (package-private, `order.web`) con `UUID subject(Jwt)` y `String email(Jwt)`, moviendo la extracción y el 401 (`OrderTokenException`) que hoy hacen `OrderController.customerId`/`customerEmail`; `OrderController` lo usa sin cambiar su contrato. — `main/web/TokenClaims.java`, `main/web/OrderController.java` — FR-015; research R11; Constitución V
- [X] T011 [P] [CODE] Crear `sealed interface AdminStatusChangeCommand` con `record Advance(UUID orderId, OrderStatus target, @Nullable String note, AdminActor by)` («`SHIPPED` o `DELIVERED`»). `Cancel` se añade en T020. — `main/application/AdminStatusChangeCommand.java` — FR-011; data-model §5; Constitución VII; depende de T004

### Cambio de estado con autor (despacho de la 007)

- [X] T012 [CODE] **Modifica (007)** `AdminOrderService.changeStatus(AdminStatusChangeCommand command)`: `switch` sobre el `sealed`; `Advance` → `findForUpdate` → 404; `SHIPPED` → `order.ship(by, note, now)`, `DELIVERED` → `order.deliver(by, note, now)` (`note` → `StatusNote` si no es `null`); `OrderTransitionException` → `OrderStatusConflictException`. `AdminOrderStatusRequest` + `@Nullable String note` (recortada en el constructor compacto con `strip()`, `@Size(min = 1, max = 500)`; `status` sigue `SHIPPED|DELIVERED` hasta T019). `AdminOrderController` construye `Advance` con `new AdminActor(TokenClaims.subject(jwt), TokenClaims.email(jwt))` desde `@AuthenticationPrincipal Jwt`. — `main/application/AdminOrderService.java`, `main/web/AdminOrderStatusRequest.java`, `main/web/AdminOrderController.java` — FR-011, FR-015; research R6, R7, R11; depende de T006, T009, T010, T011
- [X] T013 [TEST] **Modifica (007)** `AdminOrderControllerTests`: los stubs de `changeStatus(UUID, OrderStatus)` pasan a `changeStatus(any(AdminStatusChangeCommand.class))` sin cambiar sus aserciones; la fila «status CANCELLED» se deja intacta hasta T017. — `test/web/AdminOrderControllerTests.java` — SC-006; depende de T012

### Soporte de tests

- [X] T014 [P] [TEST] **Modifica (007)** `OrderTestData`: `clear()` borra `refunds` antes que `payment_attempts`; nuevos `List<Map<String, Object>> refunds(UUID orderId)` y `List<Map<String, Object>> statusChanges(UUID orderId)` (incluye `admin_id`, `admin_email`, `note`, ordenados por `sequence`). — `test/support/OrderTestData.java` — research R14; depende de T002

**Checkpoint**: `./mvnw verify` en verde: T001, T003, T005 pasan; 001–007 siguen en verde con las
excepciones de SC-006; `ModularityTests` sin violaciones.

---

## Phase 3: User Story 1 - Cancelar una orden como administrador con devolución de stock (Priority: P1) 🎯 MVP

**Goal**: el administrador cancela órdenes `PENDING_PAYMENT` o `PAID` con nota obligatoria y
`expectedStatus`; el stock vuelve una sola vez y, si estaba pagada, se reembolsa el total.

**Independent Test**: cancelar como administrador órdenes en cada estado y comprobar el estado
final, el motivo, el historial, el reembolso y el stock de cada producto.

### Tests for User Story 1

- [X] T015 [P] [US1] [TEST] Crear `AdminOrderCancelIT` (IT con HTTP; productos P y Q a 1000 con stock 7 y 4; orden 2 × P + 1 × Q creada por HTTP como CUSTOMER, y pagada por HTTP para `PAID`), un test por escenario: outline «Cancelar una orden cancelable» × 2 (`PENDING_PAYMENT`, `PAID`; `PUT /api/v1/admin/orders/{id}/status` `{"status":"CANCELLED","expectedStatus":<estado>,"note":"Pedido fraudulento"}` → 200; `CANCELLED`, `cancellationReason = ADMIN`; stock P = 7 y Q = 4; último cambio del historial admin con `changedAt`, `adminEmail` del token y `note`; un movimiento `RELEASE` con el `orderId` para P y para Q); «Cancelar una orden pagada reembolsa el pago» (total 3000 → `refund.amount = 3000`, `paymentGatewayReference` = referencia del pago aprobado, `gatewayReference` y `refundedAt` presentes; una fila en `refunds`; stock devuelto); «Cancelar una orden pendiente no genera reembolso» (`refund = null`, ninguna fila en `refunds`); outline «Cancelar una orden no cancelable» × 3 (`SHIPPED`, `DELIVERED`, `CANCELLED` con `OrderTestData`, `expectedStatus = PAID` → 409 `order-status-conflict`; estado, historial y stock sin cambios, sin movimientos `RELEASE`); «El cliente ve la cancelación de la tienda» (CUSTOMER dueño, `GET /api/v1/orders/{id}`: `CANCELLED`, `ADMIN`, la nota, `refund.amount` y `refundedAt` si estaba pagada, y ningún campo `adminEmail` en el JSON). Casos borde con test: cancelación sin `note` sobre una orden `PENDING_PAYMENT` → 400 en `note` y, en BD, estado, historial, `refunds` y stock sin cambios (complementa T017 para «Cancelar sin nota»); `expectedStatus = PAID` sobre una orden `PENDING_PAYMENT` → 409 sin cambios; cancelación tras la fecha límite (`mutableClock` + 31 min) → 409, la orden queda `CANCELLED`/`EXPIRED` y el stock vuelve una sola vez; producto despublicado → su stock vuelve igual; orden inexistente → 404. Debe fallar hasta T021. — `test/AdminOrderCancelIT.java` — FR-001, FR-002, FR-005, FR-006, FR-011, FR-013; US1 (escenarios 1–5 y 9); SC-002, SC-005; VI.4
- [X] T016 [P] [US1] [TEST] Crear `AdminOrderRefundIT` (IT con HTTP, `@MockitoBean PaymentGateway`: `charge` aprueba con referencia fija, `refund` lanza `PaymentGatewayUnavailableException`), escenario «La pasarela falla al reembolsar»: cancelar la orden `PAID` → 503 `payment-gateway-unavailable`; la orden sigue `PAID`, ninguna fila en `refunds`, historial sin el cambio, stock de P y Q sin cambios y sin movimientos `RELEASE`. Debe fallar hasta T021. — `test/AdminOrderRefundIT.java` — FR-005, FR-016; US1 «La pasarela falla al reembolsar»; research R4, R14
- [X] T017 [US1] [TEST] **Modifica (007)** `AdminOrderControllerTests`: reemplaza la fila «status CANCELLED → 400 en `status`» (excepción de SC-006, ver «Reglas»; `"PAID"`, `"FOO"` y sin `status` siguen → 400 en `status`); nuevos: outline «Cancelar sin nota» (sin `note`, `"note":""`, `"note":"   "` con `CANCELLED` → 400 `errors[].field = "note"`); sin `expectedStatus` o `"expectedStatus":"SHIPPED"` con `CANCELLED` → 400 `errors[].field = "expectedStatus"`; cuerpo inválido sobre un `orderId` inexistente → 400 y el servicio no se invoca; `orderId` mal formado → 400; flujo feliz `CANCELLED` → 200 con el comando `Cancel` capturado (nota recortada, `expectedStatus`, `AdminActor` con `sub` y `email` del token); `PaymentGatewayUnavailableException` → 503. Debe fallar hasta T021. — `test/web/AdminOrderControllerTests.java` — FR-001, FR-003, FR-015, FR-016; US1 «Cancelar sin nota»; Edge Cases (cuerpo antes de buscar); depende de T013
- [X] T018 [P] [US1] [TEST] Crear `AdminOrderConcurrencyIT` (IT con HTTP, mismo patrón de hilos y `CountDownLatch` que `test/OrderConcurrencyIT.java`, orden creada por HTTP): «Cancelación concurrente con un pago» (cancelación admin con `expectedStatus = PENDING_PAYMENT` y pago del cliente a la vez, repetido 10 veces → la orden termina `PAID` sin `RELEASE` o `CANCELLED` sin intento `APPROVED`; la que llegó segunda recibe 409 `order-status-conflict`); «Doble cancelación simultánea» (dos ADMIN distintos, orden de 2 × P → exactamente un 200 y un 409; stock de P aumenta en 2 una sola vez; un solo `RELEASE`). Caso borde con test: cancelación ↔ `SHIPPED` de otro administrador sobre una orden `PAID` → exactamente uno gana, el otro 409. Además, por FR-004 y SC-002: cancelación admin ↔ cancelación del cliente (`PUT /api/v1/orders/{id}/status` `{"status":"CANCELLED"}` del dueño) sobre una orden `PENDING_PAYMENT`, repetido 10 veces → exactamente un 200 y un 409, la orden termina `CANCELLED` con motivo `ADMIN` o `CUSTOMER` y hay un solo `RELEASE` por producto; cancelación admin ↔ `OrderExpirationService.expireDue()` con la orden vencida (`mutableClock` + 31 min), repetido 10 veces → la cancelación admin recibe 409, la orden termina `CANCELLED`/`EXPIRED` y el stock vuelve una sola vez. Debe fallar hasta T021. — `test/AdminOrderConcurrencyIT.java` — FR-004; US1 (escenarios 7–8); Edge Cases (cancelación ↔ cambio de estado); SC-002, SC-005; research R12, R14

### Implementation for User Story 1

- [X] T019 [US1] [CODE] **Modifica (007)** `AdminOrderStatusRequest`: `status` `@Pattern(regexp = "SHIPPED|DELIVERED|CANCELLED")` con `@Schema(allowableValues = {"SHIPPED", "DELIVERED", "CANCELLED"})`; `@Nullable String expectedStatus` `@Pattern(regexp = "PENDING_PAYMENT|PAID")` con `@Schema(allowableValues = {"PENDING_PAYMENT", "PAID"})`; restricción de clase `@ValidAdminStatusChange` + `ValidAdminStatusChangeValidator`: con `CANCELLED`, `note` ausente → error en el nodo `note` y `expectedStatus` ausente → error en el nodo `expectedStatus` (`buildConstraintViolationWithTemplate(...).addPropertyNode(...)`). Mensajes sin valores enviados. `GlobalExceptionHandler` sin cambios. — `main/web/AdminOrderStatusRequest.java`, `main/web/ValidAdminStatusChange.java`, `main/web/ValidAdminStatusChangeValidator.java` — FR-001, FR-003, FR-016, FR-017; contrato `AdminOrderStatusRequest`; research R7
- [X] T020 [US1] [CODE] `AdminStatusChangeCommand` + `record Cancel(UUID orderId, OrderStatus expectedStatus, String note, AdminActor by)` («`expectedStatus ∈ {PENDING_PAYMENT, PAID}`»); `AdminOrderController` mapea `CANCELLED` → `Cancel` y `SHIPPED|DELIVERED` → `Advance`. — `main/application/AdminStatusChangeCommand.java`, `main/web/AdminOrderController.java` — FR-001; data-model §5; research R1, R3; depende de T019
- [X] T021 [US1] [CODE] **Modifica (007)** `AdminOrderService`: inyecta `PaymentGateway` e `InventoryReservations`; `changeStatus` pasa a `@Transactional(noRollbackFor = OrderStatusConflictException.class)` (Javadoc con la misma invariante que `OrderCancellationService`); rama `Cancel` en el orden de research R12: `findForUpdate` → 404; `order.isPaymentOverdue(now)` → `order.cancel(EXPIRED, now)` + `inventoryReservations.release(order.getId(), order.quantitiesByProduct())` + `OrderStatusConflictException`; estado vigente ≠ `expectedStatus` → `OrderStatusConflictException` sin cambios; si `PAID` → `paymentGateway.refund(orderId, approvedPayment.gatewayReference, total)` **antes** de mutar (si lanza, revierte → 503); `order.cancelByAdmin(by, new StatusNote(note), refundReference, now)`; `inventoryReservations.release(...)` una vez. Nunca registra la nota ni correos. — `main/application/AdminOrderService.java` — FR-001, FR-002, FR-004, FR-005, FR-006; research R3, R4, R12; depende de T006, T007, T020

**Checkpoint**: T015–T018 en verde; quickstart §2 pasos 1–7.

---

## Phase 4: User Story 2 - Buscar órdenes con filtros combinables (Priority: P1)

**Goal**: el listado administrativo filtra por varios estados, correo del cliente y periodo en
America/Santiago, combinables, con el total de coincidencias.

**Independent Test**: con órdenes de varios clientes, en distintos estados y fechas, listar con
cada filtro por separado y combinados.

### Tests for User Story 2

- [X] T022 [P] [US2] [TEST] Crear `OrderSearchCriteriaTests` (unitario sin Spring): `from` → `from.atStartOfDay(America/Santiago)` inclusivo; `to` → `to.plusDays(1).atStartOfDay(America/Santiago)` exclusivo; los días de 23 y 25 horas de America/Santiago (obtenidos con `ZoneId.of("America/Santiago").getRules().nextTransition(...)`, sin fechas fijas) quedan completos; `from == to` cubre el día entero; solo `from` o solo `to` deja abierto el otro extremo; `from > to` → `IllegalArgumentException`; el conjunto de estados se copia (vacío = todos). Debe no compilar hasta T025. — `test/application/OrderSearchCriteriaTests.java` — FR-007; Edge Cases (DST, desde = hasta, un solo extremo); research R9
- [X] T023 [P] [US2] [TEST] Crear `AdminOrderSearchIT` (IT con HTTP, token ADMIN, órdenes con `OrderTestData.order(...)` y `createdAt` a las 12:00 America/Santiago de cada fecha), un test por escenario: «Filtrar por varios estados» (`?status=PAID&status=SHIPPED` → solo esas, de la más reciente a la más antigua); «Filtrar por correo del cliente» (`customer=ANA@example` → las 2 de `ana@example.com`); «Filtrar por periodo de creación» (2026-11-01, 2026-11-05, 2026-11-10; `from=2026-11-02&to=2026-11-05` → solo la del 2026-11-05); «Combinar filtros» (`status=PAID&customer=ana@&from=2026-11-05&to=2026-11-05` → solo la `PAID` de ana); «Sin resultados» (página vacía, `page.totalElements = 0`). Casos borde con test: `status=` vacío se ignora y `status=PAID&status=PAID` cuenta una vez; orden creada a las 23:59:59 local del día `to` incluida y a las 00:00 del día siguiente excluida; `customer` con `%` o `_` se busca literal; `page.totalElements` = total filtrado con `size=1`. Debe fallar hasta T028. — `test/AdminOrderSearchIT.java` — FR-007, FR-009, FR-010; US2 (escenarios 1–5); SC-001; Edge Cases (filtros vacíos/repetidos, cliente sin coincidencias); VI.4
- [X] T024 [US2] [TEST] **Modifica (007)** `AdminOrderControllerTests`: outline «Filtro inválido» × 4 (`status=FOO` → 400 `errors[].field = "status"`; `from=2026-13-40` → `from`; `from=2026-11-10&to=2026-11-01` → `from`; `customer` de 255 caracteres → `customer`) y `to=abc` → `to`; en todos el servicio no se invoca; flujo feliz con los 4 filtros → criterios capturados (`EnumSet`, `customer`, `from`, `to`). Debe fallar hasta T028. — `test/web/AdminOrderControllerTests.java` — FR-008, FR-016; US2 «Filtro inválido»; depende de T017

### Implementation for User Story 2

- [X] T025 [P] [US2] [CODE] Crear `record OrderSearchCriteria(Set<OrderStatus> statuses, @Nullable String customer, @Nullable LocalDate from, @Nullable LocalDate to)`: constructor compacto copia el conjunto (`Set.copyOf`) y rechaza `from > to`; constante `ZoneId STORE_ZONE = ZoneId.of("America/Santiago")` y métodos `@Nullable Instant createdFrom()` / `@Nullable Instant createdToExclusive()` según research R9 (la zona vive aquí, no en `AdminOrderService`, para probarla sin Spring). — `main/application/OrderSearchCriteria.java` — FR-007; data-model §5; research R9
- [X] T026 [P] [US2] [CODE] **Modifica (007)** `OrderRepository extends JpaSpecificationExecutor<Order>`; crear `OrderSpecifications` (domain) con predicados `statusIn(Set)`, `customerEmailContains(String)` (`lower(customerEmail) like %fragmento%` con `escape '\'`, escapando `\`, `%` y `_`), `createdAtFrom(Instant)` (`>=`) y `createdAtBefore(Instant)` (`<`), y un `of(...)` que combina con `and` solo los presentes. — `main/domain/OrderRepository.java`, `main/domain/OrderSpecifications.java` — FR-007; research R8
- [X] T027 [P] [US2] [CODE] Crear `AdminOrderSearchParams` (`@ParameterObject` record: `@Nullable List<@Nullable OrderStatus> status`, `@Nullable @Size(max = 254) String customer`, `@Nullable @DateTimeFormat(iso = DATE) LocalDate from`, `@Nullable @DateTimeFormat(iso = DATE) LocalDate to`; `toCriteria()` descarta `null` y deduplica en `EnumSet`) con `@ValidPeriod` de clase + `ValidPeriodValidator` («"desde" posterior a "hasta"» → nodo `from`). Estado desconocido o fecha mal formada → `typeMismatch` en el campo (enlace de datos). — `main/web/AdminOrderSearchParams.java`, `main/web/ValidPeriod.java`, `main/web/ValidPeriodValidator.java` — FR-007, FR-008, FR-010; contrato `GET /api/v1/admin/orders`; research R8
- [X] T028 [US2] [CODE] **Modifica (007)** `AdminOrderService.list(OrderSearchCriteria criteria, int page, int size)` (`@Transactional(readOnly = true)`, `findAll(OrderSpecifications.of(criteria), PageRequest.of(page, size, Sort.by(DESC, "createdAt", "id")))`: 1 consulta + 1 `count`) y `AdminOrderController` lista con `@Valid @ModelAttribute AdminOrderSearchParams` + `PageParams`. El filtro único de la 007 (`?status=PAID`) da el mismo resultado. — `main/application/AdminOrderService.java`, `main/web/AdminOrderController.java` — FR-007, FR-009, FR-010; research R8; depende de T025, T026, T027

**Checkpoint**: T022–T024 en verde; `AdminOrderIT` de la 007 («Filtrar órdenes por estado») sigue
en verde; quickstart §2 pasos 8–9.

---

## Phase 5: User Story 4 - Gestión de órdenes protegida (Priority: P1)

**Goal**: solo ADMIN busca, cambia y cancela órdenes ajenas; invitado → 401; CUSTOMER → 403,
también con cuerpo inválido.

**Independent Test**: invocar cada operación nueva sin token y con rol CUSTOMER.

Esta historia no tiene código propio: verifica la regla `/api/v1/admin/**` existente, el
`@PreAuthorize` de `AdminOrderService` y `TokenClaims` (T010, T012, T021, T028).

### Tests for User Story 4

- [X] T029 [P] [US4] [TEST] Crear `AdminOrderSecurityIT` (IT con HTTP): outline «Invitado intenta gestionar órdenes» × 2 (`GET /api/v1/admin/orders?status=PAID&customer=ana&from=2026-11-01&to=2026-11-30` y `PUT /api/v1/admin/orders/{id}/status` con cancelación válida, sin token → 401 `ProblemDetail`); outline «Cliente intenta gestionar órdenes» × 3 (CUSTOMER dueño de O: listado con filtros; cancelar O con cuerpo válido; cancelar O con `{"status":"CANCELLED"}` → 403, nunca 400; O, su historial, `refunds` y el stock sin cambios en BD). — `test/AdminOrderSecurityIT.java` — FR-015; US4 (todos los escenarios); SC-004; Constitución V; VI.3

**Checkpoint**: `AdminOrderSecurityIT` en verde; quickstart §2 paso 10.

---

## Phase 6: User Story 3 - Cambiar el estado con trazabilidad (Priority: P2)

**Goal**: cada despacho del administrador queda con su autor y nota opcional; el administrador ve
el historial completo con autores y el cliente ve las notas sin autor.

**Independent Test**: avanzar órdenes con y sin nota y consultar su detalle como administrador y
como cliente.

Esta historia no tiene código propio: verifica T006, T008, T009 y T012.

### Tests for User Story 3

- [X] T030 [P] [US3] [TEST] Crear `AdminOrderTraceIT` (IT con HTTP), un test por escenario: «Avanzar el despacho con nota» (orden `PAID`, `{"status":"SHIPPED","note":"Despachado por Chilexpress 123"}` → `SHIPPED`; historial admin con `changedAt`, `adminEmail` del token y la nota; `GET /api/v1/orders/{id}` del cliente dueño muestra la nota y ningún campo `adminEmail`); «Avanzar el despacho sin nota» (`SHIPPED → DELIVERED` sin `note` → último cambio con `adminEmail` y `note = null`); «Historial completo visto por el administrador» (orden creada y pagada por HTTP como CUSTOMER, `SHIPPED` por el administrador X y `DELIVERED` por el administrador Y → cambios en orden cronológico con `changedAt`; los de X e Y con su correo; los de creación y pago con `adminEmail = null`). Caso borde con test: historial previo a la feature (filas de `OrderTestData` con las columnas nuevas en `NULL`) se muestra sin autor ni nota (FR-014). — `test/AdminOrderTraceIT.java` — FR-011, FR-012, FR-013, FR-014; US3 (escenarios 1–3); SC-003
- [X] T031 [US3] [TEST] **Modifica (007)** `AdminOrderControllerTests`: «Nota demasiado larga» (`SHIPPED` con nota de 501 caracteres → 400 `errors[].field = "note"`, el servicio no se invoca) y nota en blanco con `SHIPPED` → 400 en `note`; `SHIPPED` con `"  nota  "` → comando `Advance` con `"nota"`. — `test/web/AdminOrderControllerTests.java` — FR-003, FR-011; US3 «Nota demasiado larga»; depende de T024

**Checkpoint**: T030–T031 en verde.

---

## Phase 7: Polish & Cross-Cutting Concerns

- [X] T032 [DOC] Contrastar `GET /v3/api-docs` (perfil `dev`) con `contracts/orders-admin-delta.yaml`: `adminListOrders` (`status` repetible, `customer`, `from`, `to`), `adminChangeOrderStatus` (`CANCELLED`, `note`, `expectedStatus`, 503), `CancellationReason` con `ADMIN`, `StatusChangeResponse.note`, `AdminStatusChangeResponse`, `RefundResponse` y `refund` en ambos detalles; ajustar `@Schema`/`@ApiResponse` ante divergencias no aceptadas (cabecera del contrato) y verificar que las rutas de 003–006 no cambian. — `main/web/*.java`, `specs/008-order-management-admin/contracts/orders-admin-delta.yaml` — FR-016, FR-017; plan «DoD»
- [X] T033 [DOC] Medir SC-007 según quickstart §3 (100 000 órdenes sintéticas en la BD del perfil `dev`; primera página sin filtros, `status`, `customer=cliente99`, `from`/`to` y los cuatro juntos; `EXPLAIN ANALYZE` de la consulta y del `count`) y anotar los tiempos aquí, debajo de esta tarea. Si alguno supera 1 s, aplicar la alternativa de research R10 en una migración nueva (nueva tarea). Borrar las filas sintéticas al terminar. — `specs/008-order-management-admin/tasks.md` — SC-007; research R10

  **Medición SC-007 (2026-11-11, perfil `dev`, PostgreSQL 18, 100 003 órdenes)** — primera página,
  tres ejecuciones, `time_total` de curl:

  | Filtro | totalElements | 1.ª | 2.ª | 3.ª |
  |--------|---------------|-----|-----|-----|
  | sin filtros | 100 003 | 58 ms | 16 ms | 16 ms |
  | `status=PAID` | 33 333 | 13 ms | 11 ms | 10 ms |
  | `customer=cliente99` | 1 111 | 67 ms | 53 ms | 52 ms |
  | `from=2026-10-01&to=2026-11-11` | 59 923 | 13 ms | 10 ms | 10 ms |
  | los cuatro juntos | 39 | 21 ms | 19 ms | 20 ms |

  `EXPLAIN ANALYZE`: `customer` solo → Seq Scan + top-N heapsort, 25,9 ms (consulta) y 21,6 ms
  (`count`); los cuatro juntos → Bitmap Index Scan en `orders_status_created_idx`, 6,2 ms y 5,3 ms;
  `count` sin filtros 8,4 ms. Todas < 1 s: no se aplica la alternativa R10. Filas sintéticas borradas.
- [X] T034 [DOC] Ejecutar `./mvnw verify` completo (cero advertencias con `-Xlint:all`; 001–007 en verde con las únicas excepciones de SC-006) y el escenario manual de `quickstart.md` §2 (pasos 1–10); `spec-reviewer` contra spec, plan y Constitución; registrar el resultado en el mensaje del último commit. — `specs/008-order-management-admin/quickstart.md` — SC-001…SC-007

---

## Dependencies & Execution Order

### Grafo de dependencias entre fases

```text
Phase 2 (Foundational) ──► US1 (3) ──► US2 (4) ──► US4 (5) ──► Polish (7)
                      └──► US3 (6, solo tests) ─────────────────┘
```

- **US1 → US2** son secuenciales porque comparten `AdminOrderService`, `AdminOrderController` y
  `AdminOrderControllerTests`; funcionalmente US2 solo necesita Foundational.
- **US4** necesita la cancelación (US1) y los filtros (US2).
- **US3** solo necesita Foundational (el despacho con autor y nota ya existe al cerrar T012); su
  `AdminOrderControllerTests` (T031) va después de T024 por compartir archivo. `AdminOrderTraceIT`
  (T030) puede correr en paralelo con US1.
- **Polish** necesita todas las historias.

### Dentro de cada fase

- `[TEST]` antes de su implementación (falla o no compila hasta entonces).
- Foundational: T001 → T002; T003 → T004; T002 + T004 + T005 → T006 → T008 → T009;
  T004 → T011; T006 + T009 + T010 + T011 → T012 → T013; T002 → T014.
- US1: T013 → T017; T019 → T020 → T021 (más T006, T007).
- US2: T017 → T024; T025 + T026 + T027 → T028.
- US3: T024 → T031.

## Parallel Opportunities (por fase)

| Fase | En paralelo |
|------|-------------|
| Foundational | T003, T005, T007, T010 desde el inicio; T004 tras T003; T011 tras T004; T014 tras T002 |
| US1 | T015, T016, T018 (T017 en serie por `AdminOrderControllerTests`) |
| US2 | T022, T023, T025, T026, T027 |
| US4 | T029 |
| US3 | T030 (también en paralelo con US1); T031 en serie |

### Parallel Example: User Story 1

```text
Task: "T015 Crear AdminOrderCancelIT en test/AdminOrderCancelIT.java"
Task: "T016 Crear AdminOrderRefundIT en test/AdminOrderRefundIT.java"
Task: "T018 Crear AdminOrderConcurrencyIT en test/AdminOrderConcurrencyIT.java"
```

### Parallel Example: User Story 2

```text
Task: "T025 Crear OrderSearchCriteria en main/application/OrderSearchCriteria.java"
Task: "T026 OrderRepository + OrderSpecifications en main/domain/"
Task: "T027 AdminOrderSearchParams + @ValidPeriod en main/web/"
```

## Trazabilidad FR → tareas

| FR | Tareas |
|----|--------|
| FR-001 | T005, T006, T015, T017, T019, T020, T021 |
| FR-002 | T015, T021 |
| FR-003 | T003, T004, T015, T017, T019, T031 |
| FR-004 | T018, T021 |
| FR-005 | T005, T006, T007, T015, T016, T021 |
| FR-006 | T015, T021 |
| FR-007 | T022, T023, T025, T026, T027, T028 |
| FR-008 | T024, T027 |
| FR-009 | T023, T028 |
| FR-010 | T023, T027, T028 (y `AdminOrderIT` de la 007) |
| FR-011 | T005, T006, T011, T012, T030, T031 |
| FR-012 | T008, T009, T030 |
| FR-013 | T008, T009, T015, T030 |
| FR-014 | T001, T005, T030 |
| FR-015 | T010, T012, T017, T029 |
| FR-016 | T016, T017, T019, T024, T032 |
| FR-017 | T009, T019, T032 |

## Trazabilidad escenarios → tests

| Historia | Escenarios | Test |
|----------|-----------|------|
| US1 | outline «cancelable» × 2, «pagada reembolsa», «pendiente no reembolsa», outline «no cancelable» × 3, «El cliente ve la cancelación» | `AdminOrderCancelIT` (T015) |
| US1 | «La pasarela falla al reembolsar» | `AdminOrderRefundIT` (T016) |
| US1 | «Cancelar sin nota» | `AdminOrderControllerTests` (T017), BD sin cambios en `AdminOrderCancelIT` (T015) |
| US1 | «Cancelación concurrente con un pago», «Doble cancelación simultánea» | `AdminOrderConcurrencyIT` (T018) |
| US2 | «varios estados», «correo», «periodo», «Combinar», «Sin resultados» | `AdminOrderSearchIT` (T023) |
| US2 | outline «Filtro inválido» × 4 | `AdminOrderControllerTests` (T024) |
| US3 | «con nota», «sin nota», «Historial completo» | `AdminOrderTraceIT` (T030) |
| US3 | «Nota demasiado larga» | `AdminOrderControllerTests` (T031) |
| US4 | outline invitado × 2, outline cliente × 3 | `AdminOrderSecurityIT` (T029) |
| Edge Cases | fuera de plazo → EXPIRED; `expectedStatus` distinto; producto despublicado; orden inexistente | `AdminOrderCancelIT` (T015) |
| Edge Cases | cancelación ↔ cambio de estado de otro administrador | `AdminOrderConcurrencyIT` (T018) |
| FR-004 / SC-002 | cancelación admin ↔ cancelación del cliente; cancelación admin ↔ expiración | `AdminOrderConcurrencyIT` (T018) |
| Edge Cases | cuerpo inválido sobre orden inexistente; ID mal formado | `AdminOrderControllerTests` (T017) |
| Edge Cases | DST, desde = hasta, un solo extremo | `OrderSearchCriteriaTests` (T022) |
| Edge Cases | filtros vacíos/repetidos; cliente sin coincidencias; comodines literales | `AdminOrderSearchIT` (T023) |
| Edge Cases | nota con espacios | `StatusNoteTests` (T003), `AdminOrderControllerTests` (T017, T031) |
| Edge Cases | historial anterior a la feature | `AdminOrderTraceIT` (T030) |

Sin test propio (cubierto por la 005/007 o fuera de alcance): cancelación ↔ ajuste manual de stock
(serializado por `InventoryReservations.release`, research R12); cuenta del administrador eliminada
(fuera de alcance).

## Implementation Strategy

### MVP (Foundational + US1)

Foundational → US1: el administrador ya anula órdenes pendientes o pagadas, con reembolso y stock
devuelto una sola vez. Validar con `AdminOrderCancelIT`, `AdminOrderRefundIT`,
`AdminOrderConcurrencyIT` y quickstart §2 pasos 1–7.

### Entrega incremental

1. US2: filtros combinables del listado.
2. US4: verificación de seguridad (sin código nuevo).
3. US3: verificación de trazabilidad (sin código nuevo).
4. Polish: contraste de OpenAPI, medición de SC-007 y verificación final.

## Notes

- Commits agrupados por fase (Conventional Commits con IDs de tarea, sin trailers):
  1. `feat(order): add V8 schema, admin actor, status notes and refund aggregate (T001–T014)`
  2. `feat(order): add admin cancellation with refund and stock release (T015–T021)`
  3. `feat(order): add combinable admin order filters, security and trace coverage (T022–T031)`
  4. `docs(order): add spec artifacts, api-docs contrast and performance check (T032–T034)`
- Al cerrar cada fase: `spec-reviewer` contra spec, plan y Constitución antes del commit.
- `[P]` = archivos distintos y sin dependencias pendientes; nunca dos `[P]` sobre el mismo archivo.
- Riesgo: el commit 1 cambia el esquema persistido (V8) y el contrato de salida de la 007
  (aditivo); el commit 2 contiene la lógica de concurrencia, reembolso y transacciones. Ambos
  merecen revisión aislada.
